package com.team.evcharging.ai;

import com.team.evcharging.ai.LlmClient.ToolSpec;
import com.team.evcharging.api.ChargingService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Backend integration layer. Every fact the assistant states comes from ChargingService.stateJson(),
 * and every change goes through the same ChargingService methods the HTTP endpoints use. Tools never
 * throw: problems come back as {"error": ...} so the model can explain them.
 */
final class Tools {

    record Outcome(boolean ok, String message, String createdVehicleId) { }

    private final ChargingService service;

    Tools(ChargingService service) {
        this.service = service;
    }

    Map<String, Object> state() {
        return MiniJson.obj(MiniJson.parse(service.stateJson()));
    }

    // ------------------------------------------------------------------ tool catalogue

    List<ToolSpec> specs(boolean admin) {
        List<ToolSpec> t = new ArrayList<>();
        t.add(spec("get_overview", "Current simulation clock, active scheduling strategy, number of free ports, charging vehicles and queue length."));
        t.add(spec("list_available_ports", "Every station with its free, occupied, reserved and out-of-service ports (power in kW) and which stations currently have free ports."));
        t.add(spec("recommend_port", "Rank the currently free ports for a vehicle by effective charging speed. Give vehicle (id or plate of an existing request) or max_kw (vehicle's maximum charging power).",
                null, "vehicle", "string", "Vehicle id (e.g. V3) or plate of an existing request", "max_kw", "number", "Vehicle maximum charging power in kW"));
        t.add(spec("get_queue", "The waiting queue in dispatch order, its length, and the user's own queue positions and number of vehicles ahead."));
        t.add(spec("get_my_requests", "Status of the charging requests made in this chat: state, station/port, battery percent, energy delivered, estimated minutes remaining, queue position."));
        t.add(spec("get_vehicle_status", "Status of any vehicle by id or plate.", List.of("vehicle"),
                "vehicle", "string", "Vehicle id (e.g. V3) or plate"));
        t.add(spec("explain_strategies", "How the FCFS and Priority-Based strategies work, which one is active, and the current queue."));
        t.add(spec("explain_order", "Facts and rule for why one vehicle is (or was) served before another. vehicle_b defaults to the user's own request.",
                List.of("vehicle_a"), "vehicle_a", "string", "Vehicle id or plate", "vehicle_b", "string", "Vehicle id or plate (optional)"));
        t.add(spec("get_simulation_summary", "Per-station busy minutes and current load, vehicle counts by state, energy delivered, busiest station and recent events."));
        t.add(spec("propose_charging_request",
                "Validate a charging request and stage it for the user's confirmation. It does NOT submit anything. Pass only values the user stated; if the result is MISSING_INFO, ask the user for exactly those items.",
                null,
                "plate", "string", "Licence plate",
                "model", "string", "Vehicle model, e.g. Renault Zoe",
                "battery_kwh", "number", "Battery capacity in kWh",
                "current_percent", "number", "Current battery level, 0-100",
                "current_kwh", "number", "Current energy in kWh (alternative to current_percent)",
                "target_percent", "number", "Target battery level, 1-100",
                "target_kwh", "number", "Target energy in kWh (alternative to target_percent)",
                "max_charge_kw", "number", "Maximum charging power the vehicle accepts, kW",
                "priority", "string", "standard, premium or emergency (default standard)"));
        t.add(spec("propose_cancel", "Stage the cancellation of one of the user's own active requests for confirmation. It does NOT cancel anything.",
                null, "vehicle", "string", "Vehicle id or plate; may be omitted when the user has exactly one active request"));
        if (admin) {
            t.add(spec("propose_advance_time", "ADMIN: stage advancing the simulation clock for confirmation.", List.of("minutes"),
                    "minutes", "integer", "Minutes to advance, 1-1440"));
            t.add(spec("propose_set_strategy", "ADMIN: stage a change of scheduling strategy for confirmation.", List.of("strategy"),
                    "strategy", "string", "fcfs or priority"));
            t.add(spec("propose_add_demo_traffic", "ADMIN: stage adding demo vehicles for confirmation."));
            t.add(spec("propose_reset_simulation", "ADMIN: stage resetting the whole simulation for confirmation."));
        }
        return t;
    }

    private static ToolSpec spec(String name, String desc) {
        return new ToolSpec(name, desc, Map.of(), List.of());
    }

    /** Properties are given as name, type, description triples. */
    private static ToolSpec spec(String name, String desc, List<String> required, String... props) {
        Map<String, Object> p = new LinkedHashMap<>();
        for (int i = 0; i + 2 < props.length; i += 3) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("type", props[i + 1]);
            d.put("description", props[i + 2]);
            p.put(props[i], d);
        }
        return new ToolSpec(name, desc, p, required == null ? List.of() : required);
    }

    Map<String, Object> call(String name, Map<String, Object> args, ChatSession s, boolean admin) {
        Map<String, Object> a = args == null ? Map.of() : args;
        try {
            return switch (name) {
                case "get_overview" -> overview();
                case "list_available_ports" -> availablePorts();
                case "recommend_port" -> recommendPort(a);
                case "get_queue" -> queue(s);
                case "get_my_requests" -> myRequests(s);
                case "get_vehicle_status" -> vehicleStatus(a);
                case "explain_strategies" -> strategies();
                case "explain_order" -> explainOrder(a, s);
                case "get_simulation_summary" -> simulationSummary();
                case "propose_charging_request" -> proposeRequest(a, s);
                case "propose_cancel" -> proposeCancel(a, s);
                case "propose_advance_time", "propose_set_strategy", "propose_add_demo_traffic", "propose_reset_simulation" ->
                        admin ? proposeAdmin(name, a, s) : forbidden();
                default -> error("Unknown tool: " + name);
            };
        } catch (IllegalArgumentException | IllegalStateException e) {
            return error(e.getMessage());
        } catch (RuntimeException e) {
            return error("The charging backend could not complete this lookup.");
        }
    }

    // ------------------------------------------------------------------ read tools

    private Map<String, Object> overview() {
        Map<String, Object> st = state();
        int free = 0;
        int usable = 0;
        int occupied = 0;
        for (Object so : MiniJson.list(st.get("stations"))) {
            for (Object po : MiniJson.list(MiniJson.obj(so).get("ports"))) {
                String status = MiniJson.str(MiniJson.obj(po), "status");
                if (!"OUT_OF_SERVICE".equals(status)) {
                    usable++;
                }
                if ("AVAILABLE".equals(status)) {
                    free++;
                }
                if ("OCCUPIED".equals(status)) {
                    occupied++;
                }
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("clock", st.get("clock"));
        m.put("strategy", st.get("strategy"));
        m.put("strategyKey", st.get("strategyKey"));
        m.put("stations", MiniJson.list(st.get("stations")).size());
        m.put("usablePorts", usable);
        m.put("freePorts", free);
        m.put("chargingNow", occupied);
        m.put("waitingInQueue", MiniJson.list(st.get("queue")).size());
        return m;
    }

    private Map<String, Object> availablePorts() {
        Map<String, Object> st = state();
        List<Object> stations = new ArrayList<>();
        List<String> withFree = new ArrayList<>();
        Map<String, Object> best = null;
        for (Object so : MiniJson.list(st.get("stations"))) {
            Map<String, Object> station = MiniJson.obj(so);
            String name = MiniJson.str(station, "name");
            List<Object> free = new ArrayList<>();
            List<Object> occupied = new ArrayList<>();
            List<Object> reserved = new ArrayList<>();
            List<Object> out = new ArrayList<>();
            double maxFree = 0;
            for (Object po : MiniJson.list(station.get("ports"))) {
                Map<String, Object> p = MiniJson.obj(po);
                double kw = MiniJson.num(p, "powerKw", 0);
                switch (MiniJson.str(p, "status")) {
                    case "AVAILABLE" -> {
                        free.add(portRow(p));
                        maxFree = Math.max(maxFree, kw);
                        if (best == null || kw > MiniJson.num(best, "powerKw", 0)) {
                            best = new LinkedHashMap<>();
                            best.put("station", name);
                            best.put("port", MiniJson.str(p, "id"));
                            best.put("powerKw", kw);
                        }
                    }
                    case "OCCUPIED" -> {
                        Map<String, Object> r = portRow(p);
                        r.put("plate", p.get("plate"));
                        r.put("batteryPercent", p.get("percent"));
                        r.put("etaMinutes", p.get("etaMinutes"));
                        occupied.add(r);
                    }
                    case "RESERVED" -> reserved.add(portRow(p));
                    default -> out.add(portRow(p));
                }
            }
            if (!free.isEmpty()) {
                withFree.add(name);
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("station", name);
            row.put("stationId", station.get("id"));
            row.put("freeCount", free.size());
            row.put("maxFreePortKw", maxFree);
            row.put("freePorts", free);
            row.put("occupiedPorts", occupied);
            row.put("reservedPorts", reserved);
            row.put("outOfServicePorts", out);
            stations.add(row);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("clock", st.get("clock"));
        m.put("stations", stations);
        m.put("stationsWithFreePorts", withFree);
        m.put("mostPowerfulFreePort", best);
        m.put("waitingInQueue", MiniJson.list(st.get("queue")).size());
        return m;
    }

    private static Map<String, Object> portRow(Map<String, Object> p) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("port", p.get("id"));
        r.put("powerKw", p.get("powerKw"));
        return r;
    }

    private Map<String, Object> recommendPort(Map<String, Object> a) {
        Map<String, Object> st = state();
        double maxKw = optNum(a, "max_kw") == null ? 0 : optNum(a, "max_kw");
        String ref = MiniJson.str(a, "vehicle");
        if (!ref.isBlank()) {
            Map<String, Object> v = findVehicle(st, ref);
            if (v == null) {
                return error("No vehicle found for '" + ref + "'.");
            }
            if (maxKw <= 0) {
                maxKw = MiniJson.num(v, "maxKw", 0);
            }
        }
        boolean known = maxKw > 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object so : MiniJson.list(st.get("stations"))) {
            Map<String, Object> station = MiniJson.obj(so);
            for (Object po : MiniJson.list(station.get("ports"))) {
                Map<String, Object> p = MiniJson.obj(po);
                if (!"AVAILABLE".equals(MiniJson.str(p, "status"))) {
                    continue;
                }
                double kw = MiniJson.num(p, "powerKw", 0);
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("station", station.get("name"));
                r.put("port", p.get("id"));
                r.put("powerKw", kw);
                r.put("effectiveKw", known ? Math.min(kw, maxKw) : kw);
                rows.add(r);
            }
        }
        rows.sort((x, y) -> Double.compare(MiniJson.num(y, "effectiveKw", 0), MiniJson.num(x, "effectiveKw", 0)));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("vehicleMaxKwKnown", known);
        m.put("vehicleMaxKw", known ? maxKw : null);
        m.put("rankedFreePorts", rows);
        m.put("recommended", rows.isEmpty() ? null : rows.get(0));
        if (rows.isEmpty()) {
            m.put("reason", "No port is free right now; a new request would join the queue ("
                    + MiniJson.list(st.get("queue")).size() + " waiting).");
        } else if (known) {
            Map<String, Object> top = rows.get(0);
            double kw = MiniJson.num(top, "powerKw", 0);
            m.put("reason", "Fastest effective speed: min(port " + fmt(kw) + " kW, vehicle limit " + fmt(maxKw)
                    + " kW) = " + fmt(MiniJson.num(top, "effectiveKw", 0)) + " kW."
                    + (kw > maxKw ? " The port is faster than the vehicle can use, so the vehicle is the limit." : ""));
        } else {
            m.put("reason", "The vehicle's maximum charging power is not known, so ports are ranked by port power only.");
        }
        m.put("note", "Compatibility (connector types) is not modelled by the system; only power and availability are considered. "
                + "When a vehicle is dispatched the system itself assigns the free port with the highest effective speed.");
        return m;
    }

    private Map<String, Object> queue(ChatSession s) {
        Map<String, Object> st = state();
        List<Object> queue = MiniJson.list(st.get("queue"));
        List<Object> mine = new ArrayList<>();
        for (Object qo : queue) {
            Map<String, Object> q = MiniJson.obj(qo);
            if (ownedIds(st, s).contains(MiniJson.str(q, "vehicleId"))) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("vehicleId", q.get("vehicleId"));
                r.put("plate", q.get("plate"));
                r.put("position", q.get("position"));
                r.put("vehiclesAhead", MiniJson.num(q, "position", 1) - 1);
                mine.add(r);
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("strategy", st.get("strategy"));
        m.put("strategyKey", st.get("strategyKey"));
        m.put("waitingCount", queue.size());
        m.put("queue", queue);
        m.put("myQueuePositions", mine);
        m.put("waitTimeEstimate", "Not available: the system has no reliable forecast for queued vehicles.");
        return m;
    }

    private Map<String, Object> myRequests(ChatSession s) {
        Map<String, Object> st = state();
        List<Object> rows = new ArrayList<>();
        for (String id : ownedIds(st, s)) {
            Map<String, Object> v = findVehicle(st, id);
            if (v != null) {
                rows.add(vehicleView(v, st));
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("clock", st.get("clock"));
        m.put("requests", rows);
        if (rows.isEmpty()) {
            m.put("note", "No charging requests have been made in this chat yet.");
        }
        return m;
    }

    private Map<String, Object> vehicleStatus(Map<String, Object> a) {
        Map<String, Object> st = state();
        String ref = MiniJson.str(a, "vehicle");
        Map<String, Object> v = findVehicle(st, ref);
        if (v == null) {
            return error("No vehicle found for '" + ref + "'.");
        }
        Map<String, Object> m = vehicleView(v, st);
        m.put("clock", st.get("clock"));
        return m;
    }

    private Map<String, Object> vehicleView(Map<String, Object> v, Map<String, Object> st) {
        String state = MiniJson.str(v, "state");
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("vehicleId", v.get("vehicleId"));
        r.put("plate", v.get("plate"));
        r.put("model", v.get("model"));
        r.put("state", state);
        r.put("priority", v.get("priority"));
        r.put("arrivalTime", v.get("arrivalTime"));
        r.put("batteryPercent", v.get("percent"));
        r.put("batteryCapacityKwh", v.get("capacityKwh"));
        r.put("maxChargeKw", v.get("maxKw"));
        switch (state) {
            case "CHARGING" -> {
                r.put("station", v.get("station"));
                r.put("port", v.get("port"));
                r.put("energyDeliveredKwh", v.get("kwh"));
                r.put("etaMinutes", v.get("etaMinutes"));
                r.put("etaNote", "Estimated by the backend at the port/vehicle charging power; it reaches the requested target level.");
            }
            case "WAITING" -> {
                r.put("queuePosition", v.get("position"));
                r.put("vehiclesAhead", MiniJson.num(v, "position", 1) - 1);
                r.put("queueSize", MiniJson.list(st.get("queue")).size());
                r.put("waitTimeEstimate", "Not available: no reliable forecast for queued vehicles.");
            }
            case "DONE" -> {
                r.put("finishedAt", v.get("finishedAt"));
                r.put("energyDeliveredKwh", v.get("kwh"));
            }
            default -> { }
        }
        return r;
    }

    private Map<String, Object> strategies() {
        Map<String, Object> st = state();
        List<Object> list = new ArrayList<>();
        list.add(Map.of("key", "fcfs", "name", "First Come First Served",
                "rule", "Vehicles are served strictly in order of arrival; the earliest arrival is dispatched first."));
        list.add(Map.of("key", "priority", "name", "Priority-Based",
                "rule", "Higher priority first: EMERGENCY, then PREMIUM, then STANDARD. Vehicles of equal priority are served by earliest arrival."));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("activeStrategy", st.get("strategy"));
        m.put("activeStrategyKey", st.get("strategyKey"));
        m.put("strategies", list);
        m.put("portSelection", "When a vehicle is dispatched it gets the free port with the highest effective speed, min(port kW, vehicle max kW).");
        m.put("queue", st.get("queue"));
        return m;
    }

    private Map<String, Object> explainOrder(Map<String, Object> a, ChatSession s) {
        Map<String, Object> st = state();
        Map<String, Object> va = findVehicle(st, MiniJson.str(a, "vehicle_a"));
        if (va == null) {
            return error("No vehicle found for '" + MiniJson.str(a, "vehicle_a") + "'.");
        }
        String refB = MiniJson.str(a, "vehicle_b");
        Map<String, Object> vb = null;
        if (!refB.isBlank()) {
            vb = findVehicle(st, refB);
            if (vb == null) {
                return error("No vehicle found for '" + refB + "'.");
            }
        } else {
            for (String id : ownedIds(st, s)) {
                Map<String, Object> v = findVehicle(st, id);
                if (v != null && !MiniJson.str(v, "vehicleId").equals(MiniJson.str(va, "vehicleId"))
                        && (vb == null || isActive(v))) {
                    vb = v;
                }
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("strategy", st.get("strategy"));
        m.put("vehicleA", vehicleView(va, st));
        if (vb == null) {
            m.put("note", "No second vehicle to compare with; ask the user which vehicle they mean.");
            return m;
        }
        m.put("vehicleB", vehicleView(vb, st));
        boolean priorityMode = "priority".equals(MiniJson.str(st, "strategyKey"));
        int wa = weight(MiniJson.str(va, "priority"));
        int wb = weight(MiniJson.str(vb, "priority"));
        double aa = MiniJson.num(va, "arrival", 0);
        double ab = MiniJson.num(vb, "arrival", 0);
        String first;
        String basis;
        if (priorityMode && wa != wb) {
            first = wa > wb ? "vehicleA" : "vehicleB";
            basis = "Priority-Based strategy: " + (wa > wb ? MiniJson.str(va, "priority") : MiniJson.str(vb, "priority"))
                    + " outranks " + (wa > wb ? MiniJson.str(vb, "priority") : MiniJson.str(va, "priority")) + ".";
        } else if (aa != ab) {
            first = aa < ab ? "vehicleA" : "vehicleB";
            basis = (priorityMode ? "Same priority, so the earlier arrival goes first." : "First Come First Served: the earlier arrival goes first.");
        } else {
            first = "tie";
            basis = "Same priority and arrival time; queue order decides.";
        }
        m.put("servedFirstUnderCurrentRule", first);
        m.put("basis", basis);
        m.put("caveat", "A vehicle that arrives while a port is free starts immediately regardless of the queue, "
                + "and the strategy may have been changed since the dispatch decision, so this is the rule's outcome under the current strategy.");
        return m;
    }

    private Map<String, Object> simulationSummary() {
        Map<String, Object> st = state();
        List<Object> rows = new ArrayList<>();
        double maxBusy = -1;
        int maxOccupied = -1;
        List<String> busiest = new ArrayList<>();
        List<String> loaded = new ArrayList<>();
        for (Object so : MiniJson.list(st.get("stations"))) {
            Map<String, Object> station = MiniJson.obj(so);
            String name = MiniJson.str(station, "name");
            double busy = 0;
            int occupied = 0;
            int usable = 0;
            for (Object po : MiniJson.list(station.get("ports"))) {
                Map<String, Object> p = MiniJson.obj(po);
                busy += MiniJson.num(p, "busyMinutes", 0);
                if ("OCCUPIED".equals(MiniJson.str(p, "status"))) {
                    occupied++;
                }
                if (!"OUT_OF_SERVICE".equals(MiniJson.str(p, "status"))) {
                    usable++;
                }
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("station", name);
            r.put("usablePorts", usable);
            r.put("occupiedNow", occupied);
            r.put("totalBusyMinutes", busy);
            rows.add(r);
            if (busy > maxBusy) {
                maxBusy = busy;
                busiest.clear();
            }
            if (busy == maxBusy) {
                busiest.add(name);
            }
            if (occupied > maxOccupied) {
                maxOccupied = occupied;
                loaded.clear();
            }
            if (occupied == maxOccupied) {
                loaded.add(name);
            }
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        double energy = 0;
        for (Object vo : MiniJson.list(st.get("vehicles"))) {
            Map<String, Object> v = MiniJson.obj(vo);
            counts.merge(MiniJson.str(v, "state"), 1, Integer::sum);
            energy += MiniJson.num(v, "kwh", 0);
        }
        List<Object> log = MiniJson.list(st.get("log"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("clock", st.get("clock"));
        m.put("strategy", st.get("strategy"));
        m.put("stations", rows);
        m.put("busiestByBusyMinutes", maxBusy > 0 ? busiest : List.of());
        m.put("mostLoadedRightNow", maxOccupied > 0 ? loaded : List.of());
        m.put("vehiclesByState", counts);
        m.put("waitingInQueue", MiniJson.list(st.get("queue")).size());
        m.put("energyDeliveredKwh", energy);
        m.put("recentEvents", log.subList(0, Math.min(10, log.size())));
        m.put("caveat", "Busy minutes only count charging sessions that have finished, and the system keeps no utilisation history; "
                + "with little simulated activity the comparison is not meaningful.");
        return m;
    }

    // ------------------------------------------------------------------ propose tools (stage only)

    private Map<String, Object> proposeRequest(Map<String, Object> a, ChatSession s) {
        Map<String, Object> st = state();
        String plate = MiniJson.str(a, "plate").trim();
        String model = MiniJson.str(a, "model").trim();
        Double cap = optNum(a, "battery_kwh");
        Double maxKw = optNum(a, "max_charge_kw");
        Double curPct = optNum(a, "current_percent");
        Double curKwh = optNum(a, "current_kwh");
        Double tgtPct = optNum(a, "target_percent");
        Double tgtKwh = optNum(a, "target_kwh");

        List<String> missing = new ArrayList<>();
        if (plate.isEmpty()) {
            missing.add("licence plate");
        }
        if (cap == null) {
            missing.add("battery capacity in kWh");
        }
        if (maxKw == null) {
            missing.add("maximum charging power in kW");
        }
        if (curPct == null && curKwh == null) {
            missing.add("current battery level");
        }
        if (tgtPct == null && tgtKwh == null) {
            missing.add("target battery level");
        }
        if (!missing.isEmpty()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("status", "MISSING_INFO");
            m.put("missing", missing);
            m.put("note", "Ask the user for these items. Do not guess vehicle specifications.");
            return m;
        }

        String priority = MiniJson.str(a, "priority").trim().toLowerCase(Locale.ROOT);
        if (priority.isEmpty()) {
            priority = "standard";
        }
        List<String> problems = new ArrayList<>();
        if (!Set.of("standard", "premium", "emergency").contains(priority)) {
            problems.add("priority must be standard, premium or emergency");
        }
        if (plate.length() > 20) {
            problems.add("plate is too long");
        }
        if (cap <= 0 || cap > 400) {
            problems.add("battery capacity must be between 0 and 400 kWh");
        }
        if (maxKw <= 0 || maxKw > 1000) {
            problems.add("maximum charging power must be between 0 and 1000 kW");
        }
        if (curKwh == null && (curPct < 0 || curPct >= 100)) {
            problems.add("current battery level must be at least 0% and below 100%");
        }
        if (tgtKwh == null && (tgtPct <= 0 || tgtPct > 100)) {
            problems.add("target battery level must be above 0% and at most 100%");
        }
        double cur = curKwh != null ? curKwh : cap * curPct / 100.0;
        double tgt = tgtKwh != null ? tgtKwh : cap * tgtPct / 100.0;
        if (cur < 0 || cur > cap) {
            problems.add("current energy must be between 0 and the battery capacity");
        }
        if (tgt > cap + 1e-9) {
            problems.add("target energy cannot exceed the battery capacity");
        }
        if (tgt <= cur) {
            problems.add("target must be higher than the current battery level");
        }
        for (Object vo : MiniJson.list(st.get("vehicles"))) {
            Map<String, Object> v = MiniJson.obj(vo);
            if (norm(MiniJson.str(v, "plate")).equals(norm(plate)) && isActive(v)) {
                problems.add("plate " + plate + " already has an active request (" + MiniJson.str(v, "state") + ")");
            }
        }
        if (!problems.isEmpty()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("status", "INVALID");
            m.put("problems", problems);
            return m;
        }

        Map<String, String> params = new LinkedHashMap<>();
        params.put("plate", plate);
        params.put("model", model.isEmpty() ? "Unknown model" : model);
        params.put("cap", String.valueOf(cap));
        params.put("charge", String.valueOf(cur));
        params.put("maxkw", String.valueOf(maxKw));
        params.put("target", String.valueOf(tgt));
        params.put("priority", priority);
        String summary = "Submit charging request for " + params.get("model") + " (" + plate + "): "
                + pct(cur, cap) + "% to " + pct(tgt, cap) + "% (" + fmt(cur) + " to " + fmt(tgt) + " kWh of a " + fmt(cap)
                + " kWh battery), max " + fmt(maxKw) + " kW, " + priority + " priority.";
        stage(s, "SUBMIT", params, summary, false);
        return awaiting(summary);
    }

    private Map<String, Object> proposeCancel(Map<String, Object> a, ChatSession s) {
        Map<String, Object> st = state();
        List<Map<String, Object>> active = new ArrayList<>();
        for (String id : ownedIds(st, s)) {
            Map<String, Object> v = findVehicle(st, id);
            if (v != null && isActive(v)) {
                active.add(v);
            }
        }
        String ref = MiniJson.str(a, "vehicle");
        Map<String, Object> target = null;
        if (!ref.isBlank()) {
            for (Map<String, Object> v : active) {
                if (norm(MiniJson.str(v, "vehicleId")).equals(norm(ref)) || norm(MiniJson.str(v, "plate")).equals(norm(ref))) {
                    target = v;
                }
            }
            if (target == null) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("status", "NOT_FOUND");
                m.put("note", "'" + ref + "' is not an active request made in this chat; only those can be cancelled here.");
                m.put("activeRequests", viewsOf(active, st));
                return m;
            }
        } else if (active.isEmpty()) {
            return Map.of("status", "NOTHING_TO_CANCEL", "note", "There is no active request made in this chat.");
        } else if (active.size() > 1) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("status", "CHOOSE");
            m.put("note", "Several active requests; ask the user which one to cancel.");
            m.put("activeRequests", viewsOf(active, st));
            return m;
        } else {
            target = active.get(0);
        }
        String where = "CHARGING".equals(MiniJson.str(target, "state"))
                ? "currently charging at " + MiniJson.str(target, "station") + ", port " + MiniJson.str(target, "port")
                : "waiting at queue position " + fmt(MiniJson.num(target, "position", 0));
        String summary = "Cancel the charging request for " + MiniJson.str(target, "plate") + " ("
                + MiniJson.str(target, "vehicleId") + ", " + where + ").";
        stage(s, "CANCEL", Map.of("vehicleId", MiniJson.str(target, "vehicleId")), summary, false);
        return awaiting(summary);
    }

    private List<Object> viewsOf(List<Map<String, Object>> vs, Map<String, Object> st) {
        List<Object> out = new ArrayList<>();
        for (Map<String, Object> v : vs) {
            out.add(vehicleView(v, st));
        }
        return out;
    }

    private Map<String, Object> proposeAdmin(String tool, Map<String, Object> a, ChatSession s) {
        String type;
        Map<String, String> params = new LinkedHashMap<>();
        String summary;
        switch (tool) {
            case "propose_advance_time" -> {
                Double mins = optNum(a, "minutes");
                if (mins == null || mins < 1 || mins > 1440 || mins != Math.rint(mins)) {
                    throw new IllegalArgumentException("minutes must be a whole number from 1 to 1440");
                }
                type = "ADVANCE";
                params.put("minutes", String.valueOf(mins.intValue()));
                summary = "Advance the simulation clock by " + mins.intValue() + " minutes.";
            }
            case "propose_set_strategy" -> {
                String k = MiniJson.str(a, "strategy").trim().toLowerCase(Locale.ROOT);
                if (!k.equals("fcfs") && !k.equals("priority")) {
                    throw new IllegalArgumentException("strategy must be fcfs or priority");
                }
                type = "STRATEGY";
                params.put("strategy", k);
                summary = "Switch the scheduling strategy to " + ("fcfs".equals(k) ? "First Come First Served" : "Priority-Based") + ".";
            }
            case "propose_add_demo_traffic" -> {
                type = "DEMO";
                summary = "Add demo vehicles to the simulation.";
            }
            default -> {
                type = "RESET";
                summary = "Reset the whole simulation: all vehicles, queues and statistics will be cleared.";
            }
        }
        stage(s, type, params, summary, true);
        return awaiting(summary);
    }

    private void stage(ChatSession s, String type, Map<String, String> params, String summary, boolean adminOnly) {
        s.pending = new PendingAction(UUID.randomUUID().toString(), type, params, summary, adminOnly, System.currentTimeMillis());
        s.stagedThisTurn = true;
    }

    private static Map<String, Object> awaiting(String summary) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", "AWAITING_CONFIRMATION");
        m.put("summary", summary);
        m.put("instruction", "Nothing has been done yet. Tell the user to review the summary and press Confirm in the card shown below your message. You cannot confirm it yourself.");
        return m;
    }

    // ------------------------------------------------------------------ execution (after user confirmation)

    Outcome execute(PendingAction a, ChatSession s, boolean admin) {
        try {
            if (a.adminOnly() && !admin) {
                return new Outcome(false, "Not authorized: administrator access is required.", null);
            }
            switch (a.type()) {
                case "SUBMIT" -> {
                    Map<String, Object> r = MiniJson.obj(MiniJson.parse(service.submit(a.params())));
                    String id = MiniJson.str(r, "vehicleId");
                    s.owned.put(id, a.params().get("plate"));
                    return new Outcome(true, describeSubmit(r), id);
                }
                case "CANCEL" -> {
                    String id = a.params().get("vehicleId");
                    if (!s.owned.containsKey(id)) {
                        return new Outcome(false, "That request does not belong to this chat.", null);
                    }
                    service.cancel(id);
                    return new Outcome(true, "The charging request for " + s.owned.get(id) + " (" + id + ") was cancelled.", null);
                }
                case "ADVANCE" -> {
                    service.advance(Integer.parseInt(a.params().get("minutes")));
                    return new Outcome(true, "Simulation advanced by " + a.params().get("minutes") + " minutes. The clock is now "
                            + MiniJson.str(state(), "clock") + ".", null);
                }
                case "STRATEGY" -> {
                    service.setStrategy(a.params().get("strategy"));
                    return new Outcome(true, "Scheduling strategy is now " + MiniJson.str(state(), "strategy") + ".", null);
                }
                case "DEMO" -> {
                    service.demo();
                    return new Outcome(true, "Demo vehicles were added to the simulation.", null);
                }
                case "RESET" -> {
                    service.reset();
                    s.owned.clear();
                    return new Outcome(true, "The simulation was reset.", null);
                }
                default -> {
                    return new Outcome(false, "Unknown action.", null);
                }
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            return new Outcome(false, "The request was rejected: " + e.getMessage(), null);
        } catch (RuntimeException e) {
            return new Outcome(false, "The charging backend could not complete the operation.", null);
        }
    }

    private static String describeSubmit(Map<String, Object> r) {
        String plate = MiniJson.str(r, "plate");
        if ("CHARGING".equals(MiniJson.str(r, "state"))) {
            return "Request accepted. " + plate + " is charging at " + MiniJson.str(r, "station") + ", port " + MiniJson.str(r, "port")
                    + " (" + fmt(MiniJson.num(r, "percent", 0)) + "% now, about " + fmt(MiniJson.num(r, "etaMinutes", 0))
                    + " min to reach the target).";
        }
        return "Request accepted. " + plate + " is waiting in the queue at position " + fmt(MiniJson.num(r, "position", 0)) + ".";
    }

    // ------------------------------------------------------------------ helpers

    /** Ids of this chat's vehicles that still exist with the same plate; drops stale ones (e.g. after a reset). */
    Set<String> ownedIds(Map<String, Object> st, ChatSession s) {
        Set<String> ids = new LinkedHashSet<>();
        s.owned.entrySet().removeIf(e -> {
            Map<String, Object> v = findVehicle(st, e.getKey());
            return v == null || !norm(MiniJson.str(v, "plate")).equals(norm(e.getValue()));
        });
        ids.addAll(s.owned.keySet());
        return ids;
    }

    /** Adopt vehicle ids the web page reports as the user's (they exist in the current state). */
    void adopt(ChatSession s, List<?> ids) {
        Map<String, Object> st = state();
        for (Object o : ids) {
            String id = String.valueOf(o);
            if (!id.matches("V\\d{1,6}") || s.owned.containsKey(id)) {
                continue;
            }
            Map<String, Object> v = findVehicle(st, id);
            if (v != null) {
                s.owned.put(id, MiniJson.str(v, "plate"));
            }
        }
    }

    private static Map<String, Object> findVehicle(Map<String, Object> st, String ref) {
        if (ref == null || ref.isBlank()) {
            return null;
        }
        String key = norm(ref);
        Map<String, Object> found = null;
        for (Object o : MiniJson.list(st.get("vehicles"))) {
            Map<String, Object> v = MiniJson.obj(o);
            if (norm(MiniJson.str(v, "vehicleId")).equals(key) || norm(MiniJson.str(v, "plate")).equals(key)) {
                if (found == null || isActive(v) || !isActive(found)) {
                    found = v;
                }
            }
        }
        return found;
    }

    private static boolean isActive(Map<String, Object> v) {
        String s = MiniJson.str(v, "state");
        return "WAITING".equals(s) || "CHARGING".equals(s);
    }

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[\\s-]", "");
    }

    private static int weight(String priority) {
        return switch (priority) {
            case "EMERGENCY" -> 3;
            case "PREMIUM" -> 2;
            default -> 1;
        };
    }

    private static Double optNum(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v == null || (v instanceof String t && t.isBlank())) {
            return null;
        }
        double d = MiniJson.num(m, key, Double.NaN);
        if (Double.isNaN(d)) {
            throw new IllegalArgumentException(key + " must be a number");
        }
        return d;
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format(Locale.ROOT, "%.1f", d);
    }

    private static String pct(double v, double cap) {
        return fmt(Math.round(v / cap * 1000.0) / 10.0);
    }

    private static Map<String, Object> error(String msg) {
        return Map.of("error", msg == null ? "Request failed." : msg);
    }

    private static Map<String, Object> forbidden() {
        return Map.of("status", "FORBIDDEN", "error", "Not authorized: administrator access is required for this operation.");
    }
}
