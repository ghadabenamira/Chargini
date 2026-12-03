package com.team.evcharging.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Per-browser conversation state. Callers synchronize on the session while using it. */
final class ChatSession {
    static final int MAX_HISTORY = 40;

    final String id;
    final List<LlmClient.Msg> history = new ArrayList<>();
    /** Vehicle ids this chat may cancel or ask about as "mine" (id -> plate, to detect stale ids after a reset). */
    final Map<String, String> owned = new LinkedHashMap<>();
    PendingAction pending;
    boolean stagedThisTurn;
    volatile long touched = System.currentTimeMillis();

    ChatSession(String id) {
        this.id = id;
    }

    /** Keep the history bounded and make sure it starts with a plain user message. */
    void trim() {
        while (history.size() > MAX_HISTORY) {
            history.remove(0);
        }
        while (!history.isEmpty()) {
            LlmClient.Msg first = history.get(0);
            if ("user".equals(first.role()) && first.text() != null) {
                break;
            }
            history.remove(0);
        }
    }
}
