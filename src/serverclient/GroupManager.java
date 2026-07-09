package serverclient;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Manages chat groups: creation, renaming, and membership.
 * Group membership changes (add/remove/rename) are restricted to the
 * group owner (the user who created it) to keep the permission model simple
 * and predictable; this can easily be relaxed to "any member" if desired.
 */
public class GroupManager {

    /** A chat group: a name, an owner, and a thread-safe member set. */
    public static class Group {
        private volatile String name;
        private final String owner;
        // CopyOnWriteArraySet: safe for frequent reads (broadcasting messages)
        // with occasional writes (add/remove member).
        private final Set<String> members = new CopyOnWriteArraySet<>();

        public Group(String name, String owner) {
            this.name = name;
            this.owner = owner;
            this.members.add(owner); // creator is automatically a member
        }

        public String getName() { return name; }
        void setName(String name) { this.name = name; }
        public String getOwner() { return owner; }
        public Set<String> getMembers() { return members; }
        public boolean isMember(String username) { return members.contains(username); }
    }

    // groupName -> Group
    private final ConcurrentHashMap<String, Group> groups = new ConcurrentHashMap<>();

    public synchronized boolean createGroup(String groupName, String owner) {
        if (groupName == null || groupName.trim().isEmpty() || groups.containsKey(groupName)) {
            return false;
        }
        groups.put(groupName, new Group(groupName, owner));
        return true;
    }

    public synchronized boolean renameGroup(String oldName, String newName, String requester) {
        Group g = groups.get(oldName);
        if (g == null || newName == null || newName.trim().isEmpty() || groups.containsKey(newName)) {
            return false;
        }
        if (!g.getOwner().equals(requester)) {
            return false; // only the owner may rename
        }
        groups.remove(oldName);
        g.setName(newName);
        groups.put(newName, g);
        return true;
    }

    public boolean addMember(String groupName, String username, String requester) {
        Group g = groups.get(groupName);
        if (g == null || !g.getOwner().equals(requester)) {
            return false;
        }
        return g.getMembers().add(username);
    }

    public boolean removeMember(String groupName, String username, String requester) {
        Group g = groups.get(groupName);
        if (g == null || !g.getOwner().equals(requester)) {
            return false;
        }
        if (username.equals(g.getOwner())) {
            return false; // cannot remove the owner
        }
        return g.getMembers().remove(username);
    }

    public Group getGroup(String groupName) {
        return groups.get(groupName);
    }

    public boolean groupExists(String groupName) {
        return groups.containsKey(groupName);
    }
}
