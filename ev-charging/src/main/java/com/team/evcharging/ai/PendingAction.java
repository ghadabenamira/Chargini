package com.team.evcharging.ai;

import java.util.LinkedHashMap;
import java.util.Map;

/** An operation the model proposed. It runs only after the user presses Confirm in the UI. */
record PendingAction(String id, String type, Map<String, String> params, String summary,
                     boolean adminOnly, long createdAt) {

    static final long TTL_MILLIS = 10 * 60 * 1000L;

    boolean expired() {
        return System.currentTimeMillis() - createdAt > TTL_MILLIS;
    }

    Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("type", type);
        m.put("summary", summary);
        return m;
    }
}
