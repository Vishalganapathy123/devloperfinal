package serverclient;

import java.io.Serializable;

/**
 * Represents a registered chat user.
 * Note: password is stored as plain text here for simplicity of the exercise.
 * In a production system this should be a salted hash (e.g. BCrypt).
 */
public class User implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String username;
    private final String password;
    private volatile boolean online;

    public User(String username, String password) {
        this.username = username;
        this.password = password;
        this.online = false;
    }

    public String getUsername() {
        return username;
    }

    public boolean checkPassword(String candidate) {
        return password != null && password.equals(candidate);
    }

    public boolean isOnline() {
        return online;
    }

    public void setOnline(boolean online) {
        this.online = online;
    }

    @Override
    public String toString() {
        return username + " [" + (online ? "ONLINE" : "OFFLINE") + "]";
    }
}
