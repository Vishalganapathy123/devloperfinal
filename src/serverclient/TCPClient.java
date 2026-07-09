package serverclient;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.util.Scanner;

/**
 * TCP chat client console application.
 *
 * Runs two loops concurrently:
 *  1. Main thread: reads user commands from the console (System.in) and
 *     sends them to the server as protocol lines.
 *  2. Background listener thread: continuously reads incoming protocol
 *     lines from the server socket and renders them as friendly chat
 *     output (e.g. "Bob ➜ You : Hi Alice").
 */
public class TCPClient {

    private final String host;
    private final int port;
    private Socket socket;
    private BufferedReader in;
    private PrintWriter out;

    // Tracks our own username locally so we can tell "sent by me" vs "sent to me".
    private volatile String username = null;

    public TCPClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public void start() {
        try {
            socket = new Socket(host, port);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream()), true);

            printBanner();

            Thread listener = new Thread(this::listenLoop, "server-listener");
            listener.setDaemon(true);
            listener.start();

            readConsoleLoop();
        } catch (IOException e) {
            System.out.println("Could not connect to server " + host + ":" + port + " -> " + e.getMessage());
        }
    }

    private void printBanner() {
        System.out.println(Utils.separator());
        System.out.println("                    TCP CHAT CLIENT");
        System.out.println(Utils.separator());
        System.out.println("Server   : " + host);
        System.out.println("Port     : " + port);
        System.out.println("Status   : CONNECTED");
        System.out.println(Utils.separator());
        printHelp();
    }

    private void printHelp() {
        System.out.println("Available Commands:");
        System.out.println("  /register <user> <pass>          - create an account");
        System.out.println("  /login <user> <pass>             - log in");
        System.out.println("  /users                            - list online users");
        System.out.println("  /msg <user> <message>             - private message");
        System.out.println("  /creategroup <group>              - create a group");
        System.out.println("  /renamegroup <old> <new>          - rename a group (owner only)");
        System.out.println("  /addmember <group> <user>         - add member (owner only)");
        System.out.println("  /removemember <group> <user>      - remove member (owner only)");
        System.out.println("  /groupmsg <group> <message>       - send a group message");
        System.out.println("  /logout                           - log out");
        System.out.println("  /quit                              - disconnect");
        System.out.println("Example: /msg Bob Hello");
        System.out.println(Utils.separator());
    }

    // ------------------------------------------------------------------
    // Console input loop (runs on main thread)
    // ------------------------------------------------------------------

    private void readConsoleLoop() {
        Scanner sc = new Scanner(System.in);
        while (true) {
            if (!sc.hasNextLine()) break;
            String line = sc.nextLine().trim();
            if (line.isEmpty()) continue;

            if (!line.startsWith("/")) {
                System.out.println("Commands must start with '/'. Type /help for the command list.");
                continue;
            }

            processConsoleCommand(line);
            if (line.equalsIgnoreCase("/quit")) break;
        }
        closeQuietly();
    }

    private void processConsoleCommand(String line) {
        // Split into at most 3 tokens: /cmd, arg1, "rest of the line" (preserves spaces in messages)
        String[] tok = line.split("\\s+", 3);
        String cmd = tok[0].toLowerCase();

        switch (cmd) {
            case "/register":
                if (tok.length < 3) { System.out.println("Usage: /register <username> <password>"); return; }
                out.println("REGISTER|" + tok[1] + "|" + tok[2]);
                break;

            case "/login":
                if (tok.length < 3) { System.out.println("Usage: /login <username> <password>"); return; }
                this.username = tok[1];
                out.println("LOGIN|" + tok[1] + "|" + tok[2]);
                break;

            case "/users":
                out.println("USERS");
                break;

            case "/msg":
                if (tok.length < 3) { System.out.println("Usage: /msg <username> <message>"); return; }
                out.println("MSG|" + tok[1] + "|" + tok[2]);
                break;

            case "/creategroup":
                if (tok.length < 2) { System.out.println("Usage: /creategroup <groupName>"); return; }
                out.println("CREATEGROUP|" + tok[1]);
                break;

            case "/renamegroup":
                if (tok.length < 3) { System.out.println("Usage: /renamegroup <oldName> <newName>"); return; }
                out.println("RENAMEGROUP|" + tok[1] + "|" + tok[2]);
                break;

            case "/addmember":
                if (tok.length < 3) { System.out.println("Usage: /addmember <group> <username>"); return; }
                out.println("ADDMEMBER|" + tok[1] + "|" + tok[2]);
                break;

            case "/removemember":
                if (tok.length < 3) { System.out.println("Usage: /removemember <group> <username>"); return; }
                out.println("REMOVEMEMBER|" + tok[1] + "|" + tok[2]);
                break;

            case "/groupmsg":
                if (tok.length < 3) { System.out.println("Usage: /groupmsg <group> <message>"); return; }
                out.println("GROUPMSG|" + tok[1] + "|" + tok[2]);
                break;

            case "/logout":
                out.println("LOGOUT");
                break;

            case "/quit":
                out.println("QUIT");
                break;

            case "/help":
                printHelp();
                break;

            default:
                System.out.println("Unknown command. Type /help for a list of commands.");
        }
    }

    // ------------------------------------------------------------------
    // Server listener loop (runs on background thread)
    // ------------------------------------------------------------------

    private void listenLoop() {
        try {
            String line;
            while ((line = in.readLine()) != null) {
                handleServerLine(line);
            }
        } catch (IOException e) {
            System.out.println("Disconnected from server.");
        }
    }

    private void handleServerLine(String line) {
        String[] p = line.split("\\|", -1);
        String tag = p[0];

        switch (tag) {
            case "OK":
                System.out.println("[OK] " + p[1]);
                break;
            case "ERR":
                System.out.println("[ERROR] " + p[1]);
                break;
            case "INFO":
                System.out.println("[INFO] " + p[1]);
                break;
            case "NOTIFY":
                System.out.println("[NOTIFY] " + p[1]);
                break;
            case "USERS":
                printUserList(p.length > 1 ? p[1] : "");
                break;
            case "PRIVATE": {
                // PRIVATE|from|to|timestamp|message
                String from = p[1], to = p[2], time = p[3], msg = p[4];
                if (from.equals(username)) {
                    System.out.println("[" + time + "] You ➜ " + to + " : " + msg);
                } else {
                    System.out.println("[" + time + "] " + from + " ➜ You : " + msg);
                }
                break;
            }
            case "GROUPMSG": {
                // GROUPMSG|group|from|timestamp|message
                String group = p[1], from = p[2], time = p[3], msg = p[4];
                String who = from.equals(username) ? "You" : from;
                System.out.println("[" + time + "] [" + group + "] " + who + " : " + msg);
                break;
            }
            case "GROUPCREATED":
                System.out.println("[GROUP] Group '" + p[1] + "' created successfully.");
                break;
            default:
                System.out.println(line);
        }
    }

    private void printUserList(String csv) {
        System.out.println("---- Online Users ----");
        if (csv.isEmpty()) {
            System.out.println("(no users online)");
        } else {
            for (String entry : csv.split(",")) {
                String[] kv = entry.split(":");
                System.out.println("  " + kv[0] + " - " + (kv.length > 1 ? kv[1] : "ONLINE"));
            }
        }
        System.out.println("-----------------------");
    }

    private void closeQuietly() {
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
            // already closed
        }
    }

    // ------------------------------------------------------------------
    // Entry point
    // ------------------------------------------------------------------

    public static void main(String[] args) {
    	String host = args.length > 0 ? args[0] : "192.168.1.169";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 12345;
        new TCPClient(host, port).start();
    }
}
