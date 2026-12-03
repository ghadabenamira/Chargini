package com.team.evcharging.ai;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/** Scripted stand-in for the language model: each generate() call pops the next scripted Reply or LlmException. */
final class FakeLlm implements LlmClient {
    boolean configured = true;
    final Deque<Object> script = new ArrayDeque<>();
    final List<List<Msg>> seenHistories = new ArrayList<>();
    List<ToolSpec> lastTools = List.of();

    FakeLlm text(String t) {
        script.add(new Reply(t, List.of(), null));
        return this;
    }

    FakeLlm call(String tool, Map<String, Object> args) {
        script.add(new Reply("", List.of(new ToolCall(tool, args)), null));
        return this;
    }

    FakeLlm fail(String msg, boolean rateLimited) {
        script.add(new LlmException(msg, rateLimited));
        return this;
    }

    @Override
    public boolean isConfigured() {
        return configured;
    }

    @Override
    public String modelName() {
        return "fake-model";
    }

    @Override
    public Reply generate(String system, List<Msg> history, List<ToolSpec> tools) throws LlmException {
        seenHistories.add(new ArrayList<>(history));
        lastTools = tools;
        Object next = script.poll();
        if (next == null) {
            throw new LlmException("script exhausted", false);
        }
        if (next instanceof LlmException e) {
            throw e;
        }
        return (Reply) next;
    }
}
