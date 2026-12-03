package com.team.evcharging.ai;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.team.evcharging.api.ChargingService;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HTTP endpoints of the assistant, registered next to the existing API:
 * GET /api/chat/status, POST /api/chat, POST /api/chat/confirm, POST /api/chat/clear.
 * Administrator access is granted per request by the X-Admin-Token header and the EV_ADMIN_TOKEN
 * environment variable; with the variable unset, administrative chat operations are disabled.
 */
public final class ChatApi {
    private static final int MAX_BODY_BYTES = 64 * 1024;

    private final ChatService chat;
    private final LlmClient llm;
    private final String adminToken;

    public ChatApi(ChargingService service) {
        this(service, GeminiClient.fromEnv(), System.getenv("EV_ADMIN_TOKEN"));
    }

    ChatApi(ChargingService service, LlmClient llm, String adminToken) {
        this.llm = llm;
        this.adminToken = adminToken == null ? "" : adminToken;
        this.chat = new ChatService(new Tools(service), llm, new SessionStore());
    }

    public void register(HttpServer server) {
        server.createContext("/api/chat", this::handle);
    }

    private void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            if ("OPTIONS".equals(method)) {
                ex.sendResponseHeaders(204, -1);
                ex.close();
                return;
            }
            Map<String, Object> out;
            switch (path) {
                case "/api/chat/status" -> {
                    requireMethod(method, "GET");
                    out = status(ex);
                }
                case "/api/chat" -> {
                    requireMethod(method, "POST");
                    Map<String, Object> in = body(ex);
                    List<Object> ids = MiniJson.list(in.get("vehicleIds"));
                    out = chat.chat(MiniJson.str(in, "sessionId"), MiniJson.str(in, "message"), ids, isAdmin(ex)).toMap();
                }
                case "/api/chat/confirm" -> {
                    requireMethod(method, "POST");
                    Map<String, Object> in = body(ex);
                    out = chat.confirm(MiniJson.str(in, "sessionId"), MiniJson.str(in, "actionId"),
                            Boolean.TRUE.equals(in.get("accept")), isAdmin(ex)).toMap();
                }
                case "/api/chat/clear" -> {
                    requireMethod(method, "POST");
                    chat.clear(MiniJson.str(body(ex), "sessionId"));
                    out = Map.of("ok", true);
                }
                default -> {
                    send(ex, 404, Map.of("error", "Not found"));
                    return;
                }
            }
            send(ex, 200, out);
        } catch (MethodNotAllowed e) {
            send(ex, 405, Map.of("error", "Method not allowed"));
        } catch (IllegalArgumentException e) {
            send(ex, 400, Map.of("error", String.valueOf(e.getMessage())));
        } catch (RuntimeException e) {
            send(ex, 500, Map.of("error", "Server error"));
        }
    }

    private Map<String, Object> status(HttpExchange ex) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("aiConfigured", llm.isConfigured());
        m.put("provider", "Gemini");
        m.put("model", llm.isConfigured() ? llm.modelName() : null);
        m.put("adminEnabled", !adminToken.isEmpty());
        m.put("adminAuthorized", isAdmin(ex));
        return m;
    }

    private boolean isAdmin(HttpExchange ex) {
        String given = ex.getRequestHeaders().getFirst("X-Admin-Token");
        return !adminToken.isEmpty() && given != null
                && MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), adminToken.getBytes(StandardCharsets.UTF_8));
    }

    private static Map<String, Object> body(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            byte[] data = in.readNBytes(MAX_BODY_BYTES + 1);
            if (data.length > MAX_BODY_BYTES) {
                throw new IllegalArgumentException("Request body too large");
            }
            return MiniJson.obj(MiniJson.parse(new String(data, StandardCharsets.UTF_8)));
        }
    }

    private static void requireMethod(String actual, String expected) {
        if (!expected.equals(actual)) {
            throw new MethodNotAllowed();
        }
    }

    private static void send(HttpExchange ex, int code, Map<String, Object> body) throws IOException {
        byte[] bytes = MiniJson.write(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static final class MethodNotAllowed extends RuntimeException {
        private static final long serialVersionUID = 1L;

        MethodNotAllowed() {
            super(null, null, false, false);
        }
    }
}
