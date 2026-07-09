package serverclient;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages the set of registered users. Backed by a ConcurrentHashMap
 * so multiple client-handler threads can register/authenticate safely
 * in parallel without external locking on reads.
 */
public class UserManager {

    // username -> User. ConcurrentHashMap gives thread-safe get/put without
    // needing to synchronize every read.
    private final ConcurrentHashMap<String, User> registeredUsers = new ConcurrentHashMap<>();

    /**
     * Registers a new user.
     * Synchronized to make the "check-then-act" (containsKey + put) atomic,
     * preventing two threads from registering the same username at once.
     */
    public synchronized boolean register(String username, String password) {
        if (username == null || username.trim().isEmpty()
                || password == null || password.trim().isEmpty()) {
            return false;
        }
        username = username.trim();
        if (registeredUsers.containsKey(username)) {
            return false; // duplicate username
        }
        registeredUsers.put(username, new User(username, password));
        return true;
    }

    public boolean authenticate(String username, String password) {
        User u = registeredUsers.get(username);
        return u != null && u.checkPassword(password);
    }

    public boolean isRegistered(String username) {
        return registeredUsers.containsKey(username);
    }

    public User getUser(String username) {
        return registeredUsers.get(username);
    }

    public int totalRegistered() {
        return registeredUsers.size();
    }
}
