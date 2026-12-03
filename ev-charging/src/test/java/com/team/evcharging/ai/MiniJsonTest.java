package com.team.evcharging.ai;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MiniJsonTest {
    @Test
    void parsesNestedStructures() {
        Map<String, Object> m = MiniJson.obj(MiniJson.parse(
                "{\"a\":1.5,\"b\":[1,2,{\"c\":\"x\"}],\"d\":null,\"e\":true,\"f\":{}}"));
        assertEquals(1.5, MiniJson.num(m, "a", 0), 0.0001);
        assertEquals(3, MiniJson.list(m.get("b")).size());
        assertEquals("x", MiniJson.str(MiniJson.obj(MiniJson.list(m.get("b")).get(2)), "c"));
        assertNull(m.get("d"));
        assertEquals(Boolean.TRUE, m.get("e"));
    }

    @Test
    void handlesEscapesAndUnicode() {
        Map<String, Object> m = MiniJson.obj(MiniJson.parse("{\"t\":\"line1\\nq\\\"x\\\" \\u00e9 \\\\\"}"));
        assertEquals("line1\nq\"x\" \u00e9 \\", MiniJson.str(m, "t"));
    }

    @Test
    void writeThenParseRoundTrips() {
        Map<String, Object> in = new java.util.LinkedHashMap<>();
        in.put("s", "a \"quote\"\n\ttab");
        in.put("n", 22.0);
        in.put("f", 7.4);
        in.put("l", List.of(1, "two", false));
        in.put("z", null);
        String json = MiniJson.write(in);
        assertTrue(json.contains("\"n\":22,"));
        assertTrue(json.contains("\"f\":7.4"));
        Map<String, Object> out = MiniJson.obj(MiniJson.parse(json));
        assertEquals("a \"quote\"\n\ttab", MiniJson.str(out, "s"));
        assertEquals(3, MiniJson.list(out.get("l")).size());
    }

    @Test
    void rejectsMalformedInput() {
        for (String bad : new String[] {"", "{", "{\"a\":}", "[1,2", "{\"a\":1} x", "\"abc", "{a:1}", "nul"}) {
            assertThrows(IllegalArgumentException.class, () -> MiniJson.parse(bad), bad);
        }
    }

    @Test
    void rejectsExcessiveNesting() {
        String deep = "[".repeat(200) + "]".repeat(200);
        assertThrows(IllegalArgumentException.class, () -> MiniJson.parse(deep));
    }

    @Test
    void accessorsAreNullSafe() {
        assertTrue(MiniJson.obj(null).isEmpty());
        assertTrue(MiniJson.list("x").isEmpty());
        assertEquals("", MiniJson.str(Map.of(), "k"));
        assertEquals(7.0, MiniJson.num(Map.of("k", "7"), "k", 0), 0.0001);
        assertEquals(3.0, MiniJson.num(Map.of("k", "abc"), "k", 3), 0.0001);
    }
}
