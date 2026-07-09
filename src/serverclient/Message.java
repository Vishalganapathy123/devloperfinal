package serverclient;

import java.io.Serializable;

/**
 * Represents a single chat message (private or group).
 * Also knows how to serialize itself into the simple pipe-delimited
 * text protocol used between server and client over the TCP socket.
 */
public class Message implements Serializable {

    private static final long serialVersionUID = 1L;

    public enum Type { PRIVATE, GROUP, SYSTEM }

    private final Type type;
    private final String sender;
    private final String receiver; // username for PRIVATE, group name for GROUP
    private final String content;
    private final String timestamp;

    public Message(Type type, String sender, String receiver, String content) {
        this.type = type;
        this.sender = sender;
        this.receiver = receiver;
        this.content = content;
        this.timestamp = Utils.currentTime();
    }

    public Type getType() { return type; }
    public String getSender() { return sender; }
    public String getReceiver() { return receiver; }
    public String getContent() { return content; }
    public String getTimestamp() { return timestamp; }

    /** Wire format: PRIVATE|sender|receiver|timestamp|content */
    public String toPrivateProtocol() {
        return "PRIVATE|" + sender + "|" + receiver + "|" + timestamp + "|" + content;
    }

    /** Wire format: GROUPMSG|groupName|sender|timestamp|content */
    public String toGroupProtocol() {
        return "GROUPMSG|" + receiver + "|" + sender + "|" + timestamp + "|" + content;
    }

    @Override
    public String toString() {
        return "[" + timestamp + "] " + sender + " -> " + receiver + " : " + content;
    }
}
