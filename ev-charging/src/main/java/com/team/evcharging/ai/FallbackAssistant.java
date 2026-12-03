package com.team.evcharging.ai;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keyword-based answers used when the language model is unavailable. It reads the same tools as the
 * AI path, so the facts are identical; it just cannot interpret free-form language.
 */
final class FallbackAssistant {
    private static final Pattern VEHICLE_ID = Pattern.compile("\\bV\\d+\\b", Pattern.CASE_INSENSITIVE);

    private FallbackAssistant() { }

    static String answer(String message, ChatSession s, Tools t, boolean admin) {
        String q = message.toLowerCase(Locale.ROOT);
        try {
            if (q.contains("cancel")) {
                return cancel(message, s, t, admin);
            }
            if (has(q, "best", "recommend", "fastest", "most powerful")) {
                return recommend(s, t, admin);
            }
            if (has(q, "queue", "ahead", "waiting", "position", "how many vehicles")) {
                return queue(s, t, admin);
            }
            if (has(q, "busiest", "utiliz", "simulation", "summary", "statistic", "events")) {
                return summary(s, t, admin);
            }
            if (has(q, "strategy", "strategies", "fcfs", "priority", "why", "before me", "served")) {
                return strategies(s, t, admin);
            }
            if (has(q, "available", "free", "where")) {
                return availability(s, t, admin);
            }
            if (has(q, "how long", "status", "progress", "my car", "my request", "my vehicle", "battery", "remaining", "eta", "full")) {
                return mine(s, t, admin);
            }
            if (has(q, "port", "station", "charge")) {
                return availability(s, t, admin);
            }
            return "I'm in basic mode right now, so I can only answer a few things by keyword: port availability, "
                    + "the waiting queue, your request status, the busiest station, how the scheduling strategies work, "
                    + "and cancelling your request. To submit a charging request, use the request form on this page.";
        } catch (RuntimeException e) {
            return "I couldn't read the charging system right now. Please try again in a moment.";
        }
    }

    private static boolean has(String q, String... words) {
        for (String w : words) {
            if (q.contains(w)) {
                return true;
            }
        }
        return false;
    }

    private static String availability(ChatSession s, Tools t, boolean admin) {
        Map<String, Object> r = t.call("list_available_ports", Map.of(), s, admin);
        if (r.containsKey("error")) {
            return String.valueOf(r.get("error"));
        }
        StringBuilder b = new StringBuilder();
        List<Object> withFree = MiniJson.list(r.get("stationsWithFreePorts"));
        b.append(withFree.isEmpty() ? "No port is free right now." : "Stations with free ports: " + join(withFree) + ".").append('\n');
        for (Object so : MiniJson.list(r.get("stations"))) {
            Map<String, Object> st = MiniJson.obj(so);
            b.append("- ").append(MiniJson.str(st, "station")).append(": ").append(fmt(MiniJson.num(st, "freeCount", 0))).append(" free");
            List<Object> free = MiniJson.list(st.get("freePorts"));
            if (!free.isEmpty()) {
                b.append(" (");
                for (int i = 0; i < free.size(); i++) {
                    Map<String, Object> p = MiniJson.obj(free.get(i));
                    b.append(i > 0 ? ", " : "").append(MiniJson.str(p, "port")).append(' ').append(fmt(MiniJson.num(p, "powerKw", 0))).append(" kW");
                }
                b.append(')');
            }
            int occupied = MiniJson.list(st.get("occupiedPorts")).size();
            if (occupied > 0) {
                b.append(", ").append(occupied).append(" in use");
            }
            b.append('\n');
        }
        Map<String, Object> best = MiniJson.obj(r.get("mostPowerfulFreePort"));
        if (!best.isEmpty()) {
            b.append("Most powerful free port: ").append(MiniJson.str(best, "port")).append(" at ").append(MiniJson.str(best, "station"))
                    .append(" (").append(fmt(MiniJson.num(best, "powerKw", 0))).append(" kW).");
        }
        return b.toString().trim();
    }

    private static String recommend(ChatSession s, Tools t, boolean admin) {
        Map<String, Object> r = t.call("recommend_port", Map.of(), s, admin);
        Map<String, Object> top = MiniJson.obj(r.get("recommended"));
        if (top.isEmpty()) {
            return MiniJson.str(r, "reason");
        }
        return "The fastest free port is " + MiniJson.str(top, "port") + " at " + MiniJson.str(top, "station") + " ("
                + fmt(MiniJson.num(top, "powerKw", 0)) + " kW). " + MiniJson.str(r, "reason")
                + " Tell me your vehicle's maximum charging power in AI mode for a vehicle-specific recommendation.";
    }

    private static String queue(ChatSession s, Tools t, boolean admin) {
        Map<String, Object> r = t.call("get_queue", Map.of(), s, admin);
        StringBuilder b = new StringBuilder();
        b.append(fmt(MiniJson.num(r, "waitingCount", 0))).append(" vehicle(s) waiting (").append(MiniJson.str(r, "strategy")).append(").\n");
        for (Object qo : MiniJson.list(r.get("queue"))) {
            Map<String, Object> q = MiniJson.obj(qo);
            b.append("- #").append(fmt(MiniJson.num(q, "position", 0))).append(' ').append(MiniJson.str(q, "plate"))
                    .append(" (").append(MiniJson.str(q, "priority")).append(")\n");
        }
        for (Object mo : MiniJson.list(r.get("myQueuePositions"))) {
            Map<String, Object> m = MiniJson.obj(mo);
            b.append("Your request ").append(MiniJson.str(m, "plate")).append(" is at position ").append(fmt(MiniJson.num(m, "position", 0)))
                    .append(": ").append(fmt(MiniJson.num(m, "vehiclesAhead", 0))).append(" vehicle(s) ahead.\n");
        }
        b.append("Estimated waiting times are not available.");
        return b.toString();
    }

    private static String mine(ChatSession s, Tools t, boolean admin) {
        Map<String, Object> r = t.call("get_my_requests", Map.of(), s, admin);
        List<Object> reqs = MiniJson.list(r.get("requests"));
        if (reqs.isEmpty()) {
            return "You have no charging requests in this chat yet.";
        }
        StringBuilder b = new StringBuilder();
        for (Object o : reqs) {
            Map<String, Object> v = MiniJson.obj(o);
            b.append("- ").append(MiniJson.str(v, "plate")).append(": ").append(MiniJson.str(v, "state")).append(", battery ")
                    .append(fmt(MiniJson.num(v, "batteryPercent", 0))).append('%');
            switch (MiniJson.str(v, "state")) {
                case "CHARGING" -> b.append(" at ").append(MiniJson.str(v, "station")).append(' ').append(MiniJson.str(v, "port"))
                        .append(", ").append(fmt(MiniJson.num(v, "energyDeliveredKwh", 0))).append(" kWh delivered, about ")
                        .append(fmt(MiniJson.num(v, "etaMinutes", 0))).append(" min remaining");
                case "WAITING" -> b.append(", queue position ").append(fmt(MiniJson.num(v, "queuePosition", 0)));
                case "DONE" -> b.append(", finished at ").append(MiniJson.str(v, "finishedAt"));
                default -> { }
            }
            b.append('\n');
        }
        return b.toString().trim();
    }

    private static String summary(ChatSession s, Tools t, boolean admin) {
        Map<String, Object> r = t.call("get_simulation_summary", Map.of(), s, admin);
        StringBuilder b = new StringBuilder();
        for (Object so : MiniJson.list(r.get("stations"))) {
            Map<String, Object> st = MiniJson.obj(so);
            b.append("- ").append(MiniJson.str(st, "station")).append(": ").append(fmt(MiniJson.num(st, "occupiedNow", 0))).append('/')
                    .append(fmt(MiniJson.num(st, "usablePorts", 0))).append(" ports in use, ")
                    .append(fmt(MiniJson.num(st, "totalBusyMinutes", 0))).append(" busy minutes\n");
        }
        List<Object> busiest = MiniJson.list(r.get("busiestByBusyMinutes"));
        b.append(busiest.isEmpty() ? "No finished charging sessions yet, so there is no busiest station by busy time."
                : "Busiest by busy minutes: " + join(busiest) + ".");
        b.append('\n').append(MiniJson.str(r, "caveat"));
        return b.toString();
    }

    private static String strategies(ChatSession s, Tools t, boolean admin) {
        Map<String, Object> r = t.call("explain_strategies", Map.of(), s, admin);
        StringBuilder b = new StringBuilder("Active strategy: " + MiniJson.str(r, "activeStrategy") + ".\n");
        for (Object o : MiniJson.list(r.get("strategies"))) {
            Map<String, Object> m = MiniJson.obj(o);
            b.append("- ").append(MiniJson.str(m, "name")).append(": ").append(MiniJson.str(m, "rule")).append('\n');
        }
        b.append(MiniJson.str(r, "portSelection"));
        return b.toString();
    }

    private static String cancel(String message, ChatSession s, Tools t, boolean admin) {
        Matcher m = VEHICLE_ID.matcher(message);
        Map<String, Object> args = m.find() ? Map.of("vehicle", m.group().toUpperCase(Locale.ROOT)) : Map.of();
        Map<String, Object> r = t.call("propose_cancel", args, s, admin);
        return switch (MiniJson.str(r, "status")) {
            case "AWAITING_CONFIRMATION" -> MiniJson.str(r, "summary") + " Please confirm below.";
            case "CHOOSE" -> "You have several active requests (" + ids(r) + "). Tell me which one, for example \"cancel V3\".";
            default -> r.containsKey("error") ? String.valueOf(r.get("error")) : MiniJson.str(r, "note");
        };
    }

    private static String ids(Map<String, Object> r) {
        StringBuilder b = new StringBuilder();
        for (Object o : MiniJson.list(r.get("activeRequests"))) {
            Map<String, Object> v = MiniJson.obj(o);
            b.append(b.length() > 0 ? ", " : "").append(MiniJson.str(v, "vehicleId")).append(' ').append(MiniJson.str(v, "plate"));
        }
        return b.toString();
    }

    private static String join(List<Object> items) {
        StringBuilder b = new StringBuilder();
        for (Object o : items) {
            b.append(b.length() > 0 ? ", " : "").append(o);
        }
        return b.toString();
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format(Locale.ROOT, "%.1f", d);
    }
}
