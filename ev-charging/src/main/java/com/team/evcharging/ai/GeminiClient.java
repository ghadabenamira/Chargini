package com.team.evcharging.ai;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Google Gemini through the REST generateContent endpoint with function calling.
 * Configuration comes from environment variables only: GEMINI_API_KEY (or GOOGLE_API_KEY),
 * GEMINI_MODEL (default gemini-2.5-flash-lite) and GEMINI_BASE_URL (for tests). The key is sent in
 * a header and is never logged or returned to the browser.
 */
public final class GeminiClient implements LlmClient {
    static final String DEFAULT_MODEL = "gemini-2.5-flash-lite";
    static final String DEFAULT_BASE = "https://generativelanguage.googleapis.com/v1beta";

    private final String apiKey;
    private final String model;
    private final String baseUrl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    GeminiClient(String apiKey, String model, String baseUrl) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        String m = model == null || model.isBlank() ? DEFAULT_MODEL : model.trim();
        if (!m.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException("Invalid GEMINI_MODEL");
        }
        this.model = m;
        this.baseUrl = baseUrl == null || baseUrl.isBlank() ? DEFAULT_BASE : baseUrl.trim().replaceAll("/+$", "");
    }

    public static GeminiClient fromEnv() {
        String key = System.getenv("GEMINI_API_KEY");
        if (key == null || key.isBlank()) {
            key = System.getenv("GOOGLE_API_KEY");
        }
        return new GeminiClient(key, System.getenv("GEMINI_MODEL"), System.getenv("GEMINI_BASE_URL"));
    }

    @Override
    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    @Override
    public String modelName() {
        return model;
    }

    @Override
    public Reply generate(String system, List<Msg> history, List<ToolSpec> tools) throws LlmException {
        if (!isConfigured()) {
            throw new LlmException("GEMINI_API_KEY is not set", false);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("systemInstruction", Map.of("parts", List.of(Map.of("text", system))));
        body.put("contents", contents(history));
        if (!tools.isEmpty()) {
            body.put("tools", List.of(Map.of("functionDeclarations", declarations(tools))));
        }
        body.put("generationConfig", Map.of("temperature", 0.2));

        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/models/" + model + ":generateContent"))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(MiniJson.write(body)))
                .build();
        HttpResponse<String> res;
        try {
            res = http.send(req, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new LlmException("Could not reach the Gemini service", false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("Request to Gemini was interrupted", false);
        }
        if (res.statusCode() == 429) {
            throw new LlmException("The Gemini free-tier rate limit was reached", true);
        }
        if (res.statusCode() >= 400) {
            throw new LlmException("Gemini returned HTTP " + res.statusCode() + apiMessage(res.body()), false);
        }
        return parse(res.body());
    }

    private static String apiMessage(String body) {
        try {
            String m = MiniJson.str(MiniJson.obj(MiniJson.obj(MiniJson.parse(body)).get("error")), "message");
            return m.isEmpty() ? "" : ": " + (m.length() > 200 ? m.substring(0, 200) : m);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private static List<Object> contents(List<Msg> history) {
        List<Object> out = new ArrayList<>();
        for (Msg m : history) {
            switch (m.role()) {
                case "user" -> out.add(Map.of("role", "user", "parts", List.of(Map.of("text", m.text()))));
                case "model" -> {
                    if (m.raw() != null) {
                        out.add(m.raw());
                        break;
                    }
                    List<Object> parts = new ArrayList<>();
                    if (m.text() != null && !m.text().isEmpty()) {
                        parts.add(Map.of("text", m.text()));
                    }
                    for (ToolCall c : m.calls()) {
                        parts.add(Map.of("functionCall", Map.of("name", c.name(), "args", c.args())));
                    }
                    out.add(Map.of("role", "model", "parts", parts));
                }
                case "tool" -> {
                    List<Object> parts = new ArrayList<>();
                    for (ToolResult r : m.results()) {
                        parts.add(Map.of("functionResponse", Map.of("name", r.name(), "response", r.result())));
                    }
                    out.add(Map.of("role", "user", "parts", parts));
                }
                default -> throw new IllegalArgumentException("Unknown role " + m.role());
            }
        }
        return out;
    }

    private static List<Object> declarations(List<ToolSpec> tools) {
        List<Object> out = new ArrayList<>();
        for (ToolSpec t : tools) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("name", t.name());
            d.put("description", t.description());
            if (!t.properties().isEmpty()) {
                Map<String, Object> props = new LinkedHashMap<>();
                for (Map.Entry<String, Object> e : t.properties().entrySet()) {
                    Map<String, Object> p = new LinkedHashMap<>(MiniJson.obj(e.getValue()));
                    p.put("type", MiniJson.str(p, "type").toUpperCase(Locale.ROOT));
                    props.put(e.getKey(), p);
                }
                Map<String, Object> schema = new LinkedHashMap<>();
                schema.put("type", "OBJECT");
                schema.put("properties", props);
                if (!t.required().isEmpty()) {
                    schema.put("required", t.required());
                }
                d.put("parameters", schema);
            }
            out.add(d);
        }
        return out;
    }

    private static Reply parse(String body) throws LlmException {
        Map<String, Object> root;
        try {
            root = MiniJson.obj(MiniJson.parse(body));
        } catch (IllegalArgumentException e) {
            throw new LlmException("Gemini returned an unreadable response", false);
        }
        List<Object> candidates = MiniJson.list(root.get("candidates"));
        if (candidates.isEmpty()) {
            String why = MiniJson.str(MiniJson.obj(root.get("promptFeedback")), "blockReason");
            throw new LlmException("Gemini returned no answer" + (why.isEmpty() ? "" : " (" + why + ")"), false);
        }
        Map<String, Object> content = new LinkedHashMap<>(MiniJson.obj(MiniJson.obj(candidates.get(0)).get("content")));
        content.putIfAbsent("role", "model");
        StringBuilder text = new StringBuilder();
        List<ToolCall> calls = new ArrayList<>();
        for (Object o : MiniJson.list(content.get("parts"))) {
            Map<String, Object> part = MiniJson.obj(o);
            if (Boolean.TRUE.equals(part.get("thought"))) {
                continue;
            }
            if (part.get("text") instanceof String t) {
                text.append(t);
            }
            if (part.containsKey("functionCall")) {
                Map<String, Object> fc = MiniJson.obj(part.get("functionCall"));
                calls.add(new ToolCall(MiniJson.str(fc, "name"), MiniJson.obj(fc.get("args"))));
            }
        }
        if (text.length() == 0 && calls.isEmpty()) {
            throw new LlmException("Gemini returned an empty answer", false);
        }
        return new Reply(text.toString().trim(), calls, content);
    }
}
