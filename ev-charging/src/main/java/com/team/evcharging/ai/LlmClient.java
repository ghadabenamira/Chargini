package com.team.evcharging.ai;

import java.util.List;
import java.util.Map;

/** Provider-neutral view of a tool-calling language model. Only {@link GeminiClient} implements it today. */
public interface LlmClient {

    record ToolCall(String name, Map<String, Object> args) { }

    record ToolResult(String name, Map<String, Object> result) { }

    /**
     * One conversation entry. role is "user", "model" or "tool". {@code raw} is the provider's own
     * representation of a model turn, kept so it can be replayed exactly (needed by some models).
     */
    record Msg(String role, String text, List<ToolCall> calls, List<ToolResult> results, Object raw) {
        static Msg user(String text) {
            return new Msg("user", text, List.of(), List.of(), null);
        }

        static Msg model(String text, List<ToolCall> calls, Object raw) {
            return new Msg("model", text, calls, List.of(), raw);
        }

        static Msg tool(List<ToolResult> results) {
            return new Msg("tool", null, List.of(), results, null);
        }
    }

    record Reply(String text, List<ToolCall> calls, Object raw) { }

    /** properties: name -> {type: string|number|integer, description: ...}. */
    record ToolSpec(String name, String description, Map<String, Object> properties, List<String> required) { }

    class LlmException extends Exception {
        private static final long serialVersionUID = 1L;
        private final boolean rateLimited;

        public LlmException(String message, boolean rateLimited) {
            super(message);
            this.rateLimited = rateLimited;
        }

        public boolean isRateLimited() {
            return rateLimited;
        }
    }

    boolean isConfigured();

    String modelName();

    Reply generate(String system, List<Msg> history, List<ToolSpec> tools) throws LlmException;
}
