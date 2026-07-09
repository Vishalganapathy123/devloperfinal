package serverclient;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Main TCP chat server.
 *
 * Responsibilities:
 *  - Listens on a ServerSocket and accepts incoming client connections.
 *  - Spawns one thread (ClientHandler) per connected client.
 *  - Owns the shared, thread-safe registry of currently-online users
 *    (a ConcurrentHashMap of username -> ClientHandler) so any handler
 *    thread can look up another user's connection to deliver a message.
 *  - Owns the UserManager and GroupManager instances shared by all handlers.
 *  - Prints professional, timestamped logs for every significant event.
 */
public class TCPServer {

    private final int port;
    private ServerSocket serverSocket;

    private final UserManager userManager = new UserManager();
    private final GroupManager groupManager = new GroupManager();

    // Thread-safe map of currently connected & logged-in clients.
    private final ConcurrentHashMap<String, ClientHandler> onlineUsers = new ConcurrentHashMap<>();

    public TCPServer(int port) {
        this.port = port;
    }

    public UserManager getUserManager() { return userManager; }
    public GroupManager getGroupManager() { return groupManager; }

    /** Starts accepting client connections. Blocks the calling thread forever. */
    public void start() {
        printBanner();
        try {
            serverSocket = new ServerSocket(port);
            while (true) {
                Socket socket = serverSocket.accept();
                ClientHandler handler = new ClientHandler(socket, this);
                Thread t = new Thread(handler, "client-" + socket.getPort());
                t.start();
            }
        } catch (IOException e) {
            System.out.println("Fatal server error: " + e.getMessage());
        }
    }

    private void printBanner() {
        System.out.println(Utils.separator());
        System.out.println("                    TCP CHAT SERVER");
        System.out.println(Utils.separator());
        System.out.println("Port      : " + port);
        System.out.println("Status    : RUNNING");
        System.out.println(Utils.separator());
        System.out.println();
    }

    // ------------------------------------------------------------------
    // Online-user registry (called by ClientHandler)
    // ------------------------------------------------------------------

    public void registerOnline(String username, ClientHandler handler) {
        onlineUsers.put(username, handler);
    }

    public void removeOnline(String username) {
        onlineUsers.remove(username);
    }

    public boolean isOnline(String username) {
        return onlineUsers.containsKey(username);
    }

    public ClientHandler getHandler(String username) {
        return onlineUsers.get(username);
    }

    public int onlineCount() {
        return onlineUsers.size();
    }

    /** Builds a CSV string "alice:ONLINE,bob:ONLINE" of all connected users. */
    public String userListString() {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (String u : onlineUsers.keySet()) {
            if (!first) sb.append(",");
            sb.append(u).append(":ONLINE");
            first = false;
        }
        return sb.toString();
    }

    public void broadcastExcept(String exceptUser, String line) {
        for (Map.Entry<String, ClientHandler> e : onlineUsers.entrySet()) {
            if (!e.getKey().equals(exceptUser)) {
                e.getValue().sendLine(line);
            }
        }
    }

    /** Pushes the latest online-user list to every connected client. */
    public void broadcastUserList() {
        String list = "USERS|" + userListString();
        for (ClientHandler h : onlineUsers.values()) {
            h.sendLine(list);
        }
    }

    public void log(String eventTitle, String... kv) {
        Utils.logEvent(eventTitle, kv);
    }

    // ------------------------------------------------------------------
    // Entry point
    // ------------------------------------------------------------------

    public static void main(String[] args) {
        int port = 12345;
        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException ignored) {
                System.out.println("Invalid port argument, defaulting to 12345");
            }
        }
        new TCPServer(port).start();
    }
}
