package com.team.evcharging.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import com.team.evcharging.api.ChargingService;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** End-to-end over real HTTP with a fake model: endpoint contracts, error codes and the admin gate. */
class ChatApiTest {
    private HttpServer server;
    private ChargingService svc;
    private FakeLlm llm;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void start() throws Exception {
        svc = new ChargingService();
        llm = new FakeLlm();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        new ChatApi(svc, llm, "s3cret").register(server);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private HttpResponse<String> send(String method, String path, String body, String adminToken) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path));
        if (adminToken != null) {
            b.header("X-Admin-Token", adminToken);
        }
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, Object> json(HttpResponse<String> r) {
        return MiniJson.obj(MiniJson.parse(r.body()));
    }

    private static String chatBody(String sessionId, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (sessionId != null) {
            m.put("sessionId", sessionId);
        }
        m.put("message", message);
        return MiniJson.write(m);
    }

    @Test
    void statusReportsConfigurationWithoutSecrets() throws Exception {
        Map<String, Object> s = json(send("GET", "/api/chat/status", null, null));
        assertEquals(Boolean.TRUE, s.get("aiConfigured"));
        assertEquals("fake-model", s.get("model"));
        assertEquals(Boolean.TRUE, s.get("adminEnabled"));
        assertEquals(Boolean.FALSE, s.get("adminAuthorized"));
        assertEquals(Boolean.FALSE, json(send("GET", "/api/chat/status", null, "wrong")).get("adminAuthorized"));
        assertEquals(Boolean.TRUE, json(send("GET", "/api/chat/status", null, "s3cret")).get("adminAuthorized"));
    }

    @Test
    void chatReturnsReplyAndSessionId() throws Exception {
        llm.text("Hello there");
        HttpResponse<String> r = send("POST", "/api/chat", chatBody(null, "hi"), null);
        assertEquals(200, r.statusCode());
        Map<String, Object> m = json(r);
        assertEquals("Hello there", m.get("reply"));
        assertEquals("ai", m.get("mode"));
        assertFalse(MiniJson.str(m, "sessionId").isEmpty());
    }

    @Test
    void badRequestsGetProperStatusCodes() throws Exception {
        assertEquals(405, send("GET", "/api/chat", null, null).statusCode());
        assertEquals(405, send("POST", "/api/chat/status", "{}", null).statusCode());
        assertEquals(400, send("POST", "/api/chat", "{not json", null).statusCode());
        assertEquals(400, send("POST", "/api/chat", chatBody(null, "   "), null).statusCode());
        assertEquals(400, send("POST", "/api/chat/confirm", "{\"sessionId\":\"nope\",\"actionId\":\"x\",\"accept\":true}", null).statusCode());
        assertEquals(404, send("GET", "/api/chat/unknown", null, null).statusCode());
        assertEquals(400, send("POST", "/api/chat", "{\"message\":\"" + "x".repeat(70_000) + "\"}", null).statusCode());
    }

    @Test
    void existingEndpointsKeepWorkingAlongsideChat() throws Exception {
        // the chat context must not shadow or break plain /api/ routes registered separately
        server.createContext("/api/", ex -> {
            byte[] b = svc.stateJson().getBytes();
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        assertTrue(send("GET", "/api/state", null, null).body().contains("\"stations\""));
        llm.text("ok");
        assertEquals(200, send("POST", "/api/chat", chatBody(null, "hi"), null).statusCode());
    }

    @Test
    void adminOperationsRequireTheTokenAtStagingAndAtConfirmation() throws Exception {
        svc.submit(new LinkedHashMap<>(Map.of("plate", "X-1", "cap", "60", "charge", "12", "maxkw", "50", "target", "54", "priority", "standard")));

        // without token the model cannot stage a reset
        llm.call("propose_reset_simulation", Map.of()).text("Not allowed.");
        Map<String, Object> denied = json(send("POST", "/api/chat", chatBody(null, "reset"), null));
        assertNull(denied.get("pending"));

        // with token it is staged, but confirming without the token is refused
        llm.call("propose_reset_simulation", Map.of()).text("Please confirm the reset.");
        Map<String, Object> staged = json(send("POST", "/api/chat", chatBody(MiniJson.str(denied, "sessionId"), "reset"), "s3cret"));
        Map<String, Object> pending = MiniJson.obj(staged.get("pending"));
        String confirmBody = "{\"sessionId\":\"" + staged.get("sessionId") + "\",\"actionId\":\"" + pending.get("id") + "\",\"accept\":true}";
        Map<String, Object> refused = json(send("POST", "/api/chat/confirm", confirmBody, null));
        assertTrue(MiniJson.str(refused, "reply").contains("Not authorized"));
        assertEquals(1, MiniJson.list(MiniJson.obj(MiniJson.parse(svc.stateJson())).get("vehicles")).size());

        // stage again and confirm with the token: now it runs
        llm.call("propose_reset_simulation", Map.of()).text("Please confirm the reset.");
        staged = json(send("POST", "/api/chat", chatBody(MiniJson.str(denied, "sessionId"), "reset"), "s3cret"));
        pending = MiniJson.obj(staged.get("pending"));
        confirmBody = "{\"sessionId\":\"" + staged.get("sessionId") + "\",\"actionId\":\"" + pending.get("id") + "\",\"accept\":true}";
        Map<String, Object> ok = json(send("POST", "/api/chat/confirm", confirmBody, "s3cret"));
        assertEquals(Boolean.TRUE, ok.get("refresh"));
        assertEquals(0, MiniJson.list(MiniJson.obj(MiniJson.parse(svc.stateJson())).get("vehicles")).size());
    }

    @Test
    void adminIsDisabledWhenNoTokenIsConfigured() throws Exception {
        server.stop(0);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        new ChatApi(svc, llm, "").register(server);
        server.start();
        Map<String, Object> s = json(send("GET", "/api/chat/status", null, ""));
        assertEquals(Boolean.FALSE, s.get("adminEnabled"));
        assertEquals(Boolean.FALSE, json(send("GET", "/api/chat/status", null, "anything")).get("adminAuthorized"));
    }

    @Test
    void unconfiguredModelStillAnswersInBasicMode() throws Exception {
        llm.configured = false;
        Map<String, Object> s = json(send("GET", "/api/chat/status", null, null));
        assertEquals(Boolean.FALSE, s.get("aiConfigured"));
        Map<String, Object> m = json(send("POST", "/api/chat", chatBody(null, "Which stations have available ports?"), null));
        assertEquals("fallback", m.get("mode"));
        assertTrue(MiniJson.str(m, "reply").contains("Stations with free ports"));
    }
}
