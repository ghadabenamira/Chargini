package com.team.evcharging.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.team.evcharging.api.ChargingService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChatServiceTest {
    private ChargingService svc;
    private Tools tools;
    private FakeLlm llm;
    private SessionStore store;
    private ChatService chat;

    @BeforeEach
    void setUp() {
        svc = new ChargingService();
        tools = new Tools(svc);
        llm = new FakeLlm();
        store = new SessionStore();
        chat = new ChatService(tools, llm, store);
    }

    private static Map<String, Object> args(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private Map<String, Object> zoeRequest() {
        return args("plate", "TN-1", "model", "Renault Zoe", "battery_kwh", 52, "current_percent", 20,
                "target_percent", 90, "max_charge_kw", 50);
    }

    private int vehicleCount() {
        return MiniJson.list(tools.state().get("vehicles")).size();
    }

    @Test
    void modelAnswerIsBuiltFromToolResults() {
        llm.call("list_available_ports", Map.of()).text("Lac 2 has free ports.");
        ChatService.Result r = chat.chat(null, "Where can I charge right now?", List.of(), false);
        assertEquals("ai", r.mode());
        assertEquals("Lac 2 has free ports.", r.reply());
        assertNull(r.notice());
        List<LlmClient.Msg> second = llm.seenHistories.get(1);
        LlmClient.Msg last = second.get(second.size() - 1);
        assertEquals("tool", last.role());
        assertTrue(MiniJson.write(last.results().get(0).result()).contains("mostPowerfulFreePort"));
    }

    @Test
    void followUpQuestionsSeeEarlierTurns() {
        llm.text("Station A and Station C.").text("Station A.");
        ChatService.Result first = chat.chat(null, "Which stations have available ports?", List.of(), false);
        chat.chat(first.sessionId(), "Which one has the most powerful port?", List.of(), false);
        List<LlmClient.Msg> h = llm.seenHistories.get(1);
        assertEquals(3, h.size());
        assertEquals("Which stations have available ports?", h.get(0).text());
        assertEquals("Station A and Station C.", h.get(1).text());
        assertEquals("Which one has the most powerful port?", h.get(2).text());
    }

    @Test
    void modelCannotSubmitAndOnlyConfirmationExecutes() {
        llm.call("propose_charging_request", zoeRequest()).text("Please confirm.");
        ChatService.Result r = chat.chat(null, "Zoe 20% to 90%", List.of(), false);
        assertNotNull(r.pending());
        assertEquals(0, vehicleCount());

        String id = String.valueOf(r.pending().get("id"));
        ChatService.Result done = chat.confirm(r.sessionId(), id, true, false);
        assertTrue(done.refresh());
        assertNotNull(done.createdVehicleId());
        assertEquals(1, vehicleCount());

        ChatService.Result again = chat.confirm(r.sessionId(), id, true, false);
        assertFalse(again.refresh());
        assertTrue(again.reply().contains("no longer valid"));
        assertEquals(1, vehicleCount());
    }

    @Test
    void decliningChangesNothing() {
        llm.call("propose_charging_request", zoeRequest()).text("Please confirm.");
        ChatService.Result r = chat.chat(null, "go", List.of(), false);
        ChatService.Result no = chat.confirm(r.sessionId(), String.valueOf(r.pending().get("id")), false, false);
        assertFalse(no.refresh());
        assertEquals(0, vehicleCount());
    }

    @Test
    void wrongOrExpiredConfirmationIsRejected() {
        llm.call("propose_charging_request", zoeRequest()).text("Please confirm.");
        ChatService.Result r = chat.chat(null, "go", List.of(), false);
        assertTrue(chat.confirm(r.sessionId(), "not-the-id", true, false).reply().contains("no longer valid"));
        assertEquals(0, vehicleCount());

        ChatSession s = store.find(r.sessionId());
        s.pending = new PendingAction("old", "SUBMIT", s.pending.params(), "old", false, 0);
        assertTrue(chat.confirm(r.sessionId(), "old", true, false).reply().contains("expired"));
        assertEquals(0, vehicleCount());
        assertThrows(IllegalArgumentException.class, () -> chat.confirm("missing-session", "x", true, false));
    }

    @Test
    void cancellationGoesThroughConfirmation() {
        llm.call("propose_charging_request", zoeRequest()).text("ok");
        ChatService.Result r = chat.chat(null, "go", List.of(), false);
        chat.confirm(r.sessionId(), String.valueOf(r.pending().get("id")), true, false);

        llm.call("propose_cancel", Map.of()).text("Confirm the cancellation.");
        ChatService.Result c = chat.chat(r.sessionId(), "Cancel my charging request", List.of(), false);
        assertNotNull(c.pending());
        assertTrue(tools.state().toString().contains("CHARGING"));
        ChatService.Result done = chat.confirm(r.sessionId(), String.valueOf(c.pending().get("id")), true, false);
        assertTrue(done.reply().contains("cancelled"));
        assertTrue(tools.state().toString().contains("CANCELLED"));
    }

    @Test
    void modelFailureFallsBackAndRollsBackHistory() {
        llm.fail("HTTP 503", false);
        ChatService.Result r = chat.chat(null, "Where can I charge my car right now?", List.of(), false);
        assertEquals("fallback", r.mode());
        assertTrue(r.notice().contains("unavailable"));
        assertTrue(r.reply().contains("Stations with free ports"));
        assertTrue(store.find(r.sessionId()).history.isEmpty());
    }

    @Test
    void rateLimitIsExplained() {
        llm.fail("limit", true);
        assertTrue(chat.chat(null, "queue?", List.of(), false).notice().contains("rate limited"));
    }

    @Test
    void failureAfterToolCallsLeavesNoDanglingHistory() {
        llm.call("get_queue", Map.of()).fail("boom", false);
        ChatService.Result r = chat.chat(null, "How many vehicles are ahead of me?", List.of(), false);
        assertEquals("fallback", r.mode());
        assertTrue(store.find(r.sessionId()).history.isEmpty());
    }

    @Test
    void missingApiKeyUsesFallbackWithNotice() {
        llm.configured = false;
        ChatService.Result r = chat.chat(null, "Which station is the busiest?", List.of(), false);
        assertEquals("fallback", r.mode());
        assertTrue(r.notice().contains("GEMINI_API_KEY"));
        assertTrue(r.reply().contains("No finished charging sessions"));
        assertTrue(llm.seenHistories.isEmpty());
    }

    @Test
    void fallbackCanCancelWithConfirmationAndExplainsStrategies() {
        llm.configured = false;
        svc.submit(new LinkedHashMap<>(Map.of("plate", "FB-1", "cap", "60", "charge", "12", "maxkw", "50", "target", "54", "priority", "standard")));
        ChatService.Result s0 = chat.chat(null, "hello", List.of(), false);
        ChatService.Result r = chat.chat(s0.sessionId(), "cancel my charging request", List.of("V1"), false);
        assertNotNull(r.pending());
        assertTrue(r.reply().contains("confirm"));
        assertTrue(tools.state().toString().contains("CHARGING"));
        chat.confirm(r.sessionId(), String.valueOf(r.pending().get("id")), true, false);
        assertTrue(tools.state().toString().contains("CANCELLED"));
        assertTrue(chat.chat(r.sessionId(), "Explain the strategy", List.of(), false).reply().contains("First Come First Served"));
    }

    @Test
    void endlessToolLoopIsStopped() {
        for (int i = 0; i < 12; i++) {
            llm.call("get_overview", Map.of());
        }
        ChatService.Result r = chat.chat(null, "loop", List.of(), false);
        assertEquals("fallback", r.mode());
        assertTrue(r.notice().contains("too many steps"));
    }

    @Test
    void adminToolsAreOfferedOnlyToAdmins() {
        llm.text("a").text("b");
        chat.chat(null, "hi", List.of(), false);
        assertFalse(llm.lastTools.stream().anyMatch(t -> t.name().equals("propose_reset_simulation")));
        chat.chat(null, "hi", List.of(), true);
        assertTrue(llm.lastTools.stream().anyMatch(t -> t.name().equals("propose_reset_simulation")));
    }

    @Test
    void nonAdminCannotStageAdminActionsEvenIfModelTriesTo() {
        llm.call("propose_reset_simulation", Map.of()).text("I can't do that.");
        ChatService.Result r = chat.chat(null, "reset everything", List.of(), false);
        assertNull(r.pending());
    }

    @Test
    void invalidMessagesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> chat.chat(null, "   ", List.of(), false));
        assertThrows(IllegalArgumentException.class, () -> chat.chat(null, null, List.of(), false));
        assertThrows(IllegalArgumentException.class, () -> chat.chat(null, "x".repeat(1001), List.of(), false));
    }

    @Test
    void clearForgetsTheConversation() {
        llm.text("hi");
        ChatService.Result r = chat.chat(null, "hello", List.of(), false);
        chat.clear(r.sessionId());
        assertNull(store.find(r.sessionId()));
    }

    @Test
    void pageSuppliedVehicleIdsMakeThemMineForStatusQuestions() {
        llm.configured = false;
        svc.submit(new LinkedHashMap<>(Map.of("plate", "UI-1", "cap", "60", "charge", "12", "maxkw", "50", "target", "54", "priority", "standard")));
        ChatService.Result r = chat.chat(null, "How long until my car is full?", List.of("V1"), false);
        assertTrue(r.reply().contains("UI-1"));
        assertTrue(r.reply().contains("min remaining"));
    }
}
