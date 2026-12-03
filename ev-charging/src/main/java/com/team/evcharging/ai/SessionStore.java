package com.team.evcharging.ai;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** In-memory chat sessions with expiry and a size cap. */
final class SessionStore {
    private static final long TTL_MILLIS = 2 * 60 * 60 * 1000L;
    private static final int MAX_SESSIONS = 500;

    private final Map<String, ChatSession> sessions = new LinkedHashMap<>();

    /** Existing session for the id, or a brand-new one. */
    synchronized ChatSession getOrCreate(String id) {
        purge();
        ChatSession s = id == null ? null : sessions.get(id);
        if (s == null) {
            while (sessions.size() >= MAX_SESSIONS) {
                sessions.remove(sessions.keySet().iterator().next());
            }
            s = new ChatSession(UUID.randomUUID().toString());
            sessions.put(s.id, s);
        }
        s.touched = System.currentTimeMillis();
        return s;
    }

    synchronized ChatSession find(String id) {
        purge();
        return id == null ? null : sessions.get(id);
    }

    synchronized void remove(String id) {
        sessions.remove(id);
    }

    private void purge() {
        long now = System.currentTimeMillis();
        Iterator<ChatSession> it = sessions.values().iterator();
        while (it.hasNext()) {
            if (now - it.next().touched > TTL_MILLIS) {
                it.remove();
            }
        }
    }
}
