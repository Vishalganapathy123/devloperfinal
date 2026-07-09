package serverclient;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;

/**
 * Handles a single connected client on its own thread.
 * Reads text-protocol commands from the socket, delegates to the
 * appropriate manager (UserManager / GroupManager), and writes
 * text-protocol responses back to this client (and, for messages,
 * to other affected clients via the server).
 *
 * Wire protocol (client -> server), fields separated by '|':
 *   REGISTER|username|password
 *   LOGIN|username|password
 *   LOGOUT
 *   USERS
 *   MSG|toUser|message text
 *   CREATEGROUP|groupName
 *   RENAMEGROUP|oldName|newName
 *   ADDMEMBER|groupName|username
 *   REMOVEMEMBER|groupName|username
 *   GROUPMSG|groupName|message text
 *   QUIT
 *
 * Wire protocol (server -> client):
 *   OK|message
 *   ERR|message
 *   INFO|message
 *   NOTIFY|message
 *   USERS|user1:ONLINE,user2:ONLINE,...
 *   PRIVATE|from|to|timestamp|message
 *   GROUPMSG|group|from|timestamp|message
 *   GROUPCREATED|group
 */
public class ClientHandler implements Runnable {

    private final Socket socket;
    private final TCPServer server;
    private BufferedReader in;
    private PrintWriter out;

    private volatile String username; // null until successfully logged in
    private volatile boolean running = true;

    public ClientHandler(Socket socket, TCPServer server) {
        this.socket = socket;
        this.server = server;
    }

    public String getUsername() {
        return username;
    }

    /** Sends one line of the protocol to this client. Synchronized so
     *  concurrent messages from different threads never interleave. */
    public synchronized void sendLine(String line) {
        if (out != null) {
            out.println(line);
        }
    }

    @Override
    public void run() {
        try {
            in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream()), true);

            sendLine("INFO|Welcome to TCP Chat Server. Please /register or /login.");

            String line;
            while (running && (line = in.readLine()) != null) {
                handleCommand(line.trim());
            }
        } catch (IOException e) {
            // Connection dropped unexpectedly (network error, client crash, etc.)
        } finally {
            disconnect("Client Closed Connection");
        }
    }

    // ------------------------------------------------------------------
    // Command dispatch
    // ------------------------------------------------------------------

    private void handleCommand(String line) {
        if (line.isEmpty()) return;

        // -1 limit keeps trailing empty fields (important for empty messages).
        String[] parts = line.split("\\|", -1);
        String cmd = parts[0].toUpperCase();

        try {
            switch (cmd) {
                case "REGISTER":     handleRegister(parts); break;
                case "LOGIN":        handleLogin(parts); break;
                case "LOGOUT":       handleLogout(); break;
                case "USERS":        handleUsers(); break;
                case "MSG":          handlePrivateMessage(parts, line); break;
                case "CREATEGROUP":  handleCreateGroup(parts); break;
                case "RENAMEGROUP":  handleRenameGroup(parts); break;
                case "ADDMEMBER":    handleAddMember(parts); break;
                case "REMOVEMEMBER": handleRemoveMember(parts); break;
                case "GROUPMSG":     handleGroupMessage(parts, line); break;
                case "QUIT":         disconnect("Client Requested Disconnect"); break;
                default:
                    sendLine("ERR|Unknown command: " + cmd);
            }
        } catch (Exception e) {
            sendLine("ERR|Server error while processing your request");
        }
    }

    // ------------------------------------------------------------------
    // Authentication
    // ------------------------------------------------------------------

    private void handleRegister(String[] p) {
        if (p.length < 3) { sendLine("ERR|Usage: REGISTER|username|password"); return; }
        boolean ok = server.getUserManager().register(p[1], p[2]);
        sendLine(ok ? "OK|Registration successful. Please login."
                    : "ERR|Username already exists or invalid input");
    }

    private void handleLogin(String[] p) {
        if (p.length < 3) { sendLine("ERR|Usage: LOGIN|username|password"); return; }
        String uname = p[1];
        String pwd = p[2];

        if (username != null) {
            sendLine("ERR|You are already logged in as " + username);
            return;
        }
        if (!server.getUserManager().authenticate(uname, pwd)) {
            sendLine("ERR|Invalid username or password");
            return;
        }
        if (server.isOnline(uname)) {
            sendLine("ERR|User already logged in from another location");
            return;
        }

        this.username = uname;
        server.getUserManager().getUser(uname).setOnline(true);
        server.registerOnline(uname, this);

        sendLine("OK|Login successful. Welcome " + uname + "!");

        server.log("CLIENT CONNECTED",
                "Username", uname,
                "IP Address", socket.getInetAddress().getHostAddress(),
                "Port", String.valueOf(socket.getPort()),
                "Online Users", String.valueOf(server.onlineCount()));

        server.broadcastExcept(uname, "NOTIFY|" + uname + " has logged in");
        server.broadcastUserList();
    }

    private void handleLogout() {
        if (!requireLogin()) return;
        String uname = username;
        int remaining = Math.max(0, server.onlineCount() - 1);
        server.log("CLIENT LOGOUT", "Username", uname, "Online Users", String.valueOf(remaining));
        sendLine("OK|You have been logged out.");
        endSession();
    }

    // ------------------------------------------------------------------
    // Online user listing
    // ------------------------------------------------------------------

    private void handleUsers() {
        if (!requireLogin()) return;
        sendLine("USERS|" + server.userListString());
    }

    // ------------------------------------------------------------------
    // Private (one-to-one) messaging
    // ------------------------------------------------------------------

    private void handlePrivateMessage(String[] p, String rawLine) {
        if (!requireLogin()) return;
        if (p.length < 3) { sendLine("ERR|Usage: MSG|username|message"); return; }

        String toUser = p[1];
        // Reconstruct content in case the message itself contained '|'.
        String prefix = "MSG|" + toUser + "|";
        String content = rawLine.length() >= prefix.length() ? rawLine.substring(prefix.length()) : "";

        if (toUser.equals(username)) {
            sendLine("ERR|You cannot message yourself");
            return;
        }

        Message msg = new Message(Message.Type.PRIVATE, username, toUser, content);
        ClientHandler target = server.getHandler(toUser);

        if (target == null) {
            if (!server.getUserManager().isRegistered(toUser)) {
                sendLine("ERR|User '" + toUser + "' does not exist");
            } else {
                sendLine("INFO|User " + toUser + " is offline. Message was not delivered.");
            }
            server.log("PRIVATE MESSAGE FAILED", "From", username, "To", toUser, "Reason", "Recipient Offline");
            return;
        }

        target.sendLine(msg.toPrivateProtocol());
        sendLine(msg.toPrivateProtocol()); // echo back so the sender's console shows it too
        server.log("PRIVATE MESSAGE", "From", username, "To", toUser, "Message", content);
    }

    // ------------------------------------------------------------------
    // Group management
    // ------------------------------------------------------------------

    private void handleCreateGroup(String[] p) {
        if (!requireLogin()) return;
        if (p.length < 2) { sendLine("ERR|Usage: CREATEGROUP|groupName"); return; }

        boolean ok = server.getGroupManager().createGroup(p[1], username);
        if (ok) {
            sendLine("GROUPCREATED|" + p[1]);
            server.log("GROUP CREATED", "Group", p[1], "Created By", username);
        } else {
            sendLine("ERR|Group already exists or invalid name");
        }
    }

    private void handleRenameGroup(String[] p) {
        if (!requireLogin()) return;
        if (p.length < 3) { sendLine("ERR|Usage: RENAMEGROUP|oldName|newName"); return; }

        boolean ok = server.getGroupManager().renameGroup(p[1], p[2], username);
        if (ok) {
            notifyGroup(p[2], "NOTIFY|Group '" + p[1] + "' was renamed to '" + p[2] + "'");
            server.log("GROUP RENAMED", "Old Name", p[1], "New Name", p[2], "By", username);
        } else {
            sendLine("ERR|Rename failed (only the owner can rename; new name must be unique)");
        }
    }

    private void handleAddMember(String[] p) {
        if (!requireLogin()) return;
        if (p.length < 3) { sendLine("ERR|Usage: ADDMEMBER|groupName|username"); return; }

        String group = p[1];
        String member = p[2];

        if (!server.getUserManager().isRegistered(member)) {
            sendLine("ERR|User '" + member + "' is not registered");
            return;
        }
        boolean ok = server.getGroupManager().addMember(group, member, username);
        if (ok) {
            sendLine("OK|" + member + " added to group " + group);
            notifyGroup(group, "NOTIFY|" + member + " was added to group " + group);
            server.log("MEMBER ADDED", "Group", group, "User", member, "By", username);
        } else {
            sendLine("ERR|Could not add member (check permissions or group existence)");
        }
    }

    private void handleRemoveMember(String[] p) {
        if (!requireLogin()) return;
        if (p.length < 3) { sendLine("ERR|Usage: REMOVEMEMBER|groupName|username"); return; }

        String group = p[1];
        String member = p[2];

        boolean ok = server.getGroupManager().removeMember(group, member, username);
        if (ok) {
            sendLine("OK|" + member + " removed from group " + group);
            notifyGroup(group, "NOTIFY|" + member + " was removed from group " + group);
            server.log("MEMBER REMOVED", "Group", group, "User", member, "By", username);
        } else {
            sendLine("ERR|Could not remove member (check permissions, ownership, or group existence)");
        }
    }

    // ------------------------------------------------------------------
    // Group messaging
    // ------------------------------------------------------------------

    private void handleGroupMessage(String[] p, String rawLine) {
        if (!requireLogin()) return;
        if (p.length < 3) { sendLine("ERR|Usage: GROUPMSG|groupName|message"); return; }

        String group = p[1];
        GroupManager.Group g = server.getGroupManager().getGroup(group);
        if (g == null) { sendLine("ERR|Group '" + group + "' does not exist"); return; }
        if (!g.isMember(username)) { sendLine("ERR|You are not a member of group " + group); return; }

        String prefix = "GROUPMSG|" + group + "|";
        String content = rawLine.length() >= prefix.length() ? rawLine.substring(prefix.length()) : "";

        Message msg = new Message(Message.Type.GROUP, username, group, content);
        for (String member : g.getMembers()) {
            ClientHandler h = server.getHandler(member);
            if (h != null) {
                h.sendLine(msg.toGroupProtocol());
            }
        }
        server.log("GROUP MESSAGE", "Group", group, "From", username, "Message", content);
    }

    private void notifyGroup(String groupName, String protocolLine) {
        GroupManager.Group g = server.getGroupManager().getGroup(groupName);
        if (g == null) return;
        for (String member : g.getMembers()) {
            ClientHandler h = server.getHandler(member);
            if (h != null) h.sendLine(protocolLine);
        }
    }

    // ------------------------------------------------------------------
    // Session lifecycle
    // ------------------------------------------------------------------

    private boolean requireLogin() {
        if (username == null) {
            sendLine("ERR|You must /login first");
            return false;
        }
        return true;
    }

    /** Marks this user offline and removes it from the online registry,
     *  without closing the socket (used for explicit /logout). */
    private void endSession() {
        if (username != null) {
            String uname = username;
            User u = server.getUserManager().getUser(uname);
            if (u != null) u.setOnline(false);
            server.removeOnline(uname);
            username = null;
            server.broadcastExcept(uname, "NOTIFY|" + uname + " has logged out");
            server.broadcastUserList();
        }
    }

    /** Fully disconnects the client: cleans up session state and closes the socket. */
    private void disconnect(String reason) {
        if (!running) return;
        running = false;

        if (username != null) {
            String uname = username;
            int remaining = Math.max(0, server.onlineCount() - 1);
            server.log("CLIENT DISCONNECTED", "Username", uname, "Reason", reason,
                    "Online Users", String.valueOf(remaining));
            endSession();
        }

        try {
            socket.close();
        } catch (IOException ignored) {
            // socket already closed; nothing more to do
        }
    }
}
