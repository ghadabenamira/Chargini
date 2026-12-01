package com.team.evcharging.api;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tiny JSON helpers (flat objects only), so the project needs no extra libraries. */
final class Json {
    private static final Pattern KV = Pattern.compile(
            "\"([^\"]+)\"\\s*:\\s*(?:\"((?:[^\"\\\\]|\\\\.)*)\"|(-?[0-9.]+(?:[eE][-+]?[0-9]+)?|true|false|null))");

    private Json() { }

    static Map<String, String> parseFlat(String body) {
        Map<String, String> m = new HashMap<>();
        if (body == null) {
            return m;
        }
        Matcher x = KV.matcher(body);
        while (x.find()) {
            String v = x.group(2) != null
                    ? x.group(2).replace("\\\"", "\"").replace("\\\\", "\\")
                    : x.group(3);
            m.put(x.group(1), v);
        }
        return m;
    }

    static String q(String s) {
        if (s == null) {
            return "null";
        }
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\t' -> b.append("\\t");
                default -> b.append(c < 0x20 ? ' ' : c);
            }
        }
        return b.append('"').toString();
    }

    static String num(double d) {
        return String.format(Locale.ROOT, "%.1f", d);
    }

    static String error(String message) {
        return "{\"error\":" + q(message) + "}";
    }
}
