# TCP Socket Chat Application (Java)

A multi-client chat system built with plain `java.net.Socket` / `ServerSocket`,
threads, and `java.util.concurrent` collections — no Spring, no WebSocket, no
external libraries.

---

## 1. Folder Structure

```
ChatApp/
├── src/
│   └── serverclient/
│       ├── TCPServer.java      # Server entry point, accepts connections
│       ├── ClientHandler.java  # One thread per connected client, protocol logic
│       ├── TCPClient.java      # Client console application
│       ├── UserManager.java    # Thread-safe registration / login
│       ├── GroupManager.java   # Thread-safe group CRUD + membership
│       ├── Message.java        # Message model + wire-protocol serialization
│       ├── User.java           # User model
│       └── Utils.java          # Timestamp + console log formatting
└── README.md
```

All classes live in a single package, `serverclient`, matching the required
project layout.

---

## 2. How Each Class Works

**`User.java`** — Plain data object: username, password, online flag.
(Password is stored as plain text for simplicity; swap in a hash like
`BCrypt`/`SHA-256` for real use.)

**`Message.java`** — Represents one chat message (private, group, or system)
and knows how to turn itself into a line of the wire protocol
(`PRIVATE|from|to|time|text` or `GROUPMSG|group|from|time|text`).

**`UserManager.java`** — Owns a `ConcurrentHashMap<String, User>` of all
*registered* accounts. `register()` is `synchronized` so two threads can't
create the same username at once (atomic check-then-insert). `authenticate()`
checks credentials for login.

**`GroupManager.java`** — Owns a `ConcurrentHashMap<String, Group>` of all
groups. `Group` is a small nested class holding a name, an owner, and a
`CopyOnWriteArraySet<String>` of members (safe for the "read often, write
rarely" pattern of broadcasting to members). Creating, renaming, adding, and
removing members are all permission-checked against the group owner.

**`ClientHandler.java`** — The heart of the server. One instance per
connected socket, run on its own `Thread`. It:
1. Reads lines from the socket (`BufferedReader`).
2. Parses the pipe-delimited command (`REGISTER`, `LOGIN`, `MSG`, `GROUPMSG`, …).
3. Calls into `UserManager` / `GroupManager` as needed.
4. Writes responses back with a `synchronized sendLine()` (prevents
   interleaved output when multiple threads write to the same client, e.g.
   a private message arriving while a broadcast is also being sent).
5. On disconnect (graceful `/quit`, `/logout`, or a dropped socket caught via
   `IOException`), cleans up the online-user registry and notifies others.

**`TCPServer.java`** — Boots a `ServerSocket`, loops on `accept()`, and spins
up a new `ClientHandler` thread per connection. Owns the single shared
`ConcurrentHashMap<String, ClientHandler>` of *online* users (username →
handler) so any client-handler thread can look up another user's live
connection to deliver a message. Also owns the one shared `UserManager` and
`GroupManager` instance used by every handler. Prints all server logs via
`Utils.logEvent()`.

**`TCPClient.java`** — The console client. Runs two loops:
- **Main thread**: reads `/commands` typed by the user and sends them to the
  server as protocol lines.
- **Background daemon thread**: continuously reads incoming lines from the
  server and renders them as friendly chat text (e.g. `Bob ➜ You : Hi Alice`).

**`Utils.java`** — Shared helpers: `HH:mm:ss` timestamps and a formatter that
prints the professional, boxed server log entries shown in the spec.

---

## 3. Wire Protocol (for reference / extension)

Client → Server (one command per line, `|`-delimited):
```
REGISTER|username|password
LOGIN|username|password
LOGOUT
USERS
MSG|toUser|message text
CREATEGROUP|groupName
RENAMEGROUP|oldName|newName
ADDMEMBER|groupName|username
REMOVEMEMBER|groupName|username
GROUPMSG|groupName|message text
QUIT
```

Server → Client:
```
OK|message
ERR|message
INFO|message
NOTIFY|message
USERS|alice:ONLINE,bob:ONLINE
PRIVATE|from|to|timestamp|message
GROUPMSG|group|from|timestamp|message
GROUPCREATED|group
```

Because messages are reconstructed with `String.substring()` (not a naive
`split`), message text may itself safely contain `|` characters.

---

## 4. Compiling & Running — Command Line

```bash
# From the ChatApp/ directory:
javac -d bin src/serverclient/*.java

# Terminal 1 — start the server (default port 12345)
java -cp bin serverclient.TCPServer
# or a custom port:
java -cp bin serverclient.TCPServer 5000

# Terminal 2 — start client "Alice"
java -cp bin serverclient.TCPClient 127.0.0.1 12345

# Terminal 3 — start client "Bob"
java -cp bin serverclient.TCPClient 127.0.0.1 12345
```

---

## 5. Compiling & Running — Eclipse

1. **File → New → Java Project** → name it `ChatApp` (uncheck "use default
   location" if you want to point it at this folder, or just create a new
   project and copy the 8 `.java` files into `src/serverclient/`).
2. Right-click `src` → **New → Package** → name it `serverclient` (skip if
   you copied the folder as-is — Eclipse will detect the package from the
   `package serverclient;` line automatically).
3. Copy/import all 8 `.java` files into `src/serverclient/`.
4. Right-click `TCPServer.java` → **Run As → Java Application**.
   The Console view will show the server banner and `Status : RUNNING`.
5. Right-click `TCPClient.java` → **Run As → Java Application**.
   Because `TCPClient` needs its own console/input stream per instance,
   run it multiple times via **Run Configurations → New Launch Configuration**
   (Eclipse will open a separate Console tab per launch — use the console's
   dropdown/pin icon to switch between simulated clients, or preferably run
   each client from an external terminal with `java -cp bin serverclient.TCPClient`
   so each gets its own real terminal window for typing).
6. Type `/register alice pass123` then `/login alice pass123` in the client
   console, and repeat with a second client for `bob`.

> Tip: Eclipse's embedded Console can get confusing with multiple running
> clients since each needs independent keyboard input. For the cleanest demo,
> export runnable jars (**Right-click project → Export → Runnable JAR File**)
> and launch each client from its own OS terminal window.

---

## 6. Sample Execution — Two Clients

**Server console:**
```
============================================================
                    TCP CHAT SERVER
============================================================
Port      : 12345
Status    : RUNNING
============================================================

[10:30:20] CLIENT CONNECTED
   Username      : Alice
   IP Address    : 127.0.0.1
   Port          : 54321
   Online Users  : 1

[10:30:45] CLIENT CONNECTED
   Username      : Bob
   IP Address    : 127.0.0.1
   Port          : 54402
   Online Users  : 2

[10:31:02] PRIVATE MESSAGE
   From          : Alice
   To            : Bob
   Message       : Hello

[10:31:15] GROUP CREATED
   Group         : Team1
   Created By    : Alice

[10:31:20] MEMBER ADDED
   Group         : Team1
   User          : Bob
   By            : Alice

[10:32:10] CLIENT DISCONNECTED
   Username      : Bob
   Reason        : Client Closed Connection
   Online Users  : 1
```

**Client A (Alice) console:**
```
============================================================
                    TCP CHAT CLIENT
============================================================
Server   : 127.0.0.1
Port     : 12345
Status   : CONNECTED
============================================================
Available Commands:
  /register <user> <pass>
  /login <user> <pass>
  /users
  /msg <user> <message>
  /creategroup <group>
  /renamegroup <old> <new>
  /addmember <group> <user>
  /removemember <group> <user>
  /groupmsg <group> <message>
  /logout
  /quit
Example: /msg Bob Hello
============================================================
> /register alice pass123
[OK] Registration successful. Please login.
> /login alice pass123
[OK] Login successful. Welcome alice!
> /msg Bob Hello
[10:31:02] You ➜ Bob : Hello
[NOTIFY] Bob has logged in
> /creategroup Team1
[GROUP] Group 'Team1' created successfully.
> /addmember Team1 Bob
[OK] Bob added to group Team1
> /groupmsg Team1 Welcome to the team!
[10:31:25] [Team1] You : Welcome to the team!
```

**Client B (Bob) console:**
```
> /register bob pass456
[OK] Registration successful. Please login.
> /login bob pass456
[OK] Login successful. Welcome bob!
[10:31:02] Alice ➜ You : Hello
[NOTIFY] bob was added to group Team1
[10:31:25] [Team1] alice : Welcome to the team!
> /quit
```

---

## 7. Feature Checklist

| Requirement | Where it's implemented |
|---|---|
| Multi-client, multithreaded | `TCPServer.start()` spawns a `Thread` per `ClientHandler` |
| Register / Login / Logout | `UserManager` + `ClientHandler.handleRegister/Login/Logout` |
| Prevent duplicate concurrent logins | `TCPServer.isOnline()` check in `handleLogin` |
| Graceful disconnect handling | `try/catch(IOException)` + `finally { disconnect(...) }` in `ClientHandler.run()` |
| Private chat w/ timestamps | `Message.toPrivateProtocol()`, rendered client-side as `X ➜ Y : msg` |
| Offline recipient notice | `handlePrivateMessage` → `INFO|User X is offline...` |
| Online user list, live updates | `TCPServer.broadcastUserList()` called on every login/logout |
| Group create/rename/add/remove/message | `GroupManager` + corresponding `ClientHandler` handlers |
| Membership-restricted group messages | `GroupManager.Group.isMember()` check before delivery |
| Professional server logs | `Utils.logEvent()` |
| Thread-safe collections | `ConcurrentHashMap` (users, online registry), `CopyOnWriteArraySet` (group members) |

---

## 8. Design Notes / Possible Extensions

- Passwords are stored in memory, in plain text — fine for a learning
  project; swap in password hashing + persistent storage (a file or embedded
  DB) for anything real.
- Currently all state is in-memory and resets when the server restarts. Add
  simple file/JSON persistence in `UserManager`/`GroupManager` if you need
  data to survive restarts.
- Group management (rename/add/remove) is restricted to the group *owner*.
  Relax `GroupManager` if you want any member to manage the group.
