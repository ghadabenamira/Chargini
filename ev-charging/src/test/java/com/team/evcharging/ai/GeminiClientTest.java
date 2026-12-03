package com.team.evcharging.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Runs GeminiClient against a local fake of the Gemini REST API; no network or real key is used. */
class GeminiClientTest {
    private HttpServer server;
    private volatile int status = 200;
    private volatile String responseBody = "";
    private volatile String lastPath;
    private volatile String lastQuery;
    private volatile String lastKeyHeader;
    private volatile String lastBody;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            lastPath = ex.getRequestURI().getPath();
            lastQuery = ex.getRequestURI().getQuery();
            lastKeyHeader = ex.getRequestHeaders().getFirst("x-goog-api-key");
            lastBody = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] b = responseBody.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private GeminiClient client() {
        return new GeminiClient("SECRET-KEY", "gemini-test", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta");
    }

    private static final List<LlmClient.ToolSpec> TOOLS = List.of(
            new LlmClient.ToolSpec("get_queue", "queue", Map.of(), List.of()),
            new LlmClient.ToolSpec("recommend_port", "rank", Map.of("max_kw", Map.of("type", "number", "description", "kW")), List.of("max_kw")));

    @Test
    void sendsKeyOnlyInHeaderAndBuildsFunctionDeclarations() throws Exception {
        responseBody = "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"Hello\"}]}}]}";
        LlmClient.Reply r = client().generate("SYS", List.of(LlmClient.Msg.user("hi")), TOOLS);
        assertEquals("Hello", r.text());
        assertEquals("/v1beta/models/gemini-test:generateContent", lastPath);
        assertNull(lastQuery);
        assertEquals("SECRET-KEY", lastKeyHeader);
        assertFalse(lastBody.contains("SECRET-KEY"));
        Map<String, Object> body = MiniJson.obj(MiniJson.parse(lastBody));
        assertEquals("SYS", MiniJson.str(MiniJson.obj(MiniJson.list(MiniJson.obj(body.get("systemInstruction")).get("parts")).get(0)), "text"));
        Map<String, Object> tool = MiniJson.obj(MiniJson.list(body.get("tools")).get(0));
        List<Object> decls = MiniJson.list(tool.get("functionDeclarations"));
        assertEquals(2, decls.size());
        assertFalse(MiniJson.obj(decls.get(0)).containsKey("parameters"));
        Map<String, Object> params = MiniJson.obj(MiniJson.obj(decls.get(1)).get("parameters"));
        assertEquals("OBJECT", params.get("type"));
        assertEquals("NUMBER", MiniJson.str(MiniJson.obj(MiniJson.obj(params.get("properties")).get("max_kw")), "type"));
        assertEquals(List.of("max_kw"), params.get("required"));
    }

    @Test
    void parsesFunctionCallsSkipsThoughtsAndReplaysRawContent() throws Exception {
        responseBody = "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":["
                + "{\"text\":\"private reasoning\",\"thought\":true},"
                + "{\"functionCall\":{\"name\":\"recommend_port\",\"args\":{\"max_kw\":11}},\"thoughtSignature\":\"sig-123\"}]}}]}";
        LlmClient.Reply r = client().generate("S", List.of(LlmClient.Msg.user("best port?")), TOOLS);
        assertEquals("", r.text());
        assertEquals(1, r.calls().size());
        assertEquals("recommend_port", r.calls().get(0).name());
        assertEquals(11.0, MiniJson.num(r.calls().get(0).args(), "max_kw", 0), 0.0001);

        responseBody = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"done\"}]}}]}";
        client().generate("S", List.of(
                LlmClient.Msg.user("best port?"),
                LlmClient.Msg.model(r.text(), r.calls(), r.raw()),
                LlmClient.Msg.tool(List.of(new LlmClient.ToolResult("recommend_port", Map.of("ok", true))))), TOOLS);
        assertTrue(lastBody.contains("\"thoughtSignature\":\"sig-123\""));
        assertTrue(lastBody.contains("\"functionResponse\""));
        assertTrue(lastBody.contains("\"name\":\"recommend_port\""));
    }

    @Test
    void rateLimitIsFlagged() {
        status = 429;
        responseBody = "{\"error\":{\"message\":\"quota\"}}";
        LlmClient.LlmException e = assertThrows(LlmClient.LlmException.class,
                () -> client().generate("S", List.of(LlmClient.Msg.user("x")), TOOLS));
        assertTrue(e.isRateLimited());
    }

    @Test
    void serverErrorsDoNotLeakTheKey() {
        status = 500;
        responseBody = "{\"error\":{\"message\":\"internal problem\"}}";
        LlmClient.LlmException e = assertThrows(LlmClient.LlmException.class,
                () -> client().generate("S", List.of(LlmClient.Msg.user("x")), TOOLS));
        assertFalse(e.isRateLimited());
        assertTrue(e.getMessage().contains("HTTP 500"));
        assertTrue(e.getMessage().contains("internal problem"));
        assertFalse(e.getMessage().contains("SECRET-KEY"));
    }

    @Test
    void blockedOrEmptyAnswersAreErrors() {
        responseBody = "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}";
        LlmClient.LlmException e = assertThrows(LlmClient.LlmException.class,
                () -> client().generate("S", List.of(LlmClient.Msg.user("x")), TOOLS));
        assertTrue(e.getMessage().contains("SAFETY"));
        responseBody = "not json";
        assertThrows(LlmClient.LlmException.class, () -> client().generate("S", List.of(LlmClient.Msg.user("x")), TOOLS));
        responseBody = "{\"candidates\":[{\"content\":{\"parts\":[]}}]}";
        assertThrows(LlmClient.LlmException.class, () -> client().generate("S", List.of(LlmClient.Msg.user("x")), TOOLS));
    }

    @Test
    void unreachableServiceIsAnError() {
        GeminiClient dead = new GeminiClient("k", "gemini-test", "http://127.0.0.1:1/v1beta");
        assertThrows(LlmClient.LlmException.class, () -> dead.generate("S", List.of(LlmClient.Msg.user("x")), TOOLS));
    }

    @Test
    void configurationIsValidated() {
        assertFalse(new GeminiClient("", null, null).isConfigured());
        assertFalse(new GeminiClient(null, null, null).isConfigured());
        assertEquals(GeminiClient.DEFAULT_MODEL, new GeminiClient("k", " ", null).modelName());
        assertThrows(IllegalArgumentException.class, () -> new GeminiClient("k", "../evil?x=1", null));
        assertThrows(LlmClient.LlmException.class,
                () -> new GeminiClient("", null, null).generate("S", List.of(LlmClient.Msg.user("x")), TOOLS));
    }
}
