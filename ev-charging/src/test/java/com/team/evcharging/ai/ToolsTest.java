package com.team.evcharging.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.team.evcharging.api.ChargingService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ToolsTest {
    private ChargingService svc;
    private Tools tools;
    private ChatSession s;

    @BeforeEach
    void setUp() {
        svc = new ChargingService();
        tools = new Tools(svc);
        s = new ChatSession("test");
    }

    private static Map<String, Object> args(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static Map<String, String> veh(String plate, String priority) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("plate", plate);
        p.put("cap", "60");
        p.put("charge", "12");
        p.put("maxkw", "50");
        p.put("target", "54");
        p.put("priority", priority);
        return p;
    }

    private Map<String, Object> call(String name, Map<String, Object> a) {
        return tools.call(name, a, s, false);
    }

    private Map<String, Object> fullRequest(String plate) {
        return args("plate", plate, "model", "Renault Zoe", "battery_kwh", 60, "current_percent", 20,
                "target_percent", 90, "max_charge_kw", 50);
    }

    private int vehicleCount() {
        return MiniJson.list(tools.state().get("vehicles")).size();
    }

    private void fillAllPorts() {
        for (int i = 1; i <= 4; i++) {
            svc.submit(veh("F-" + i, "standard"));
        }
    }

    @Test
    void availabilityComesFromBackendState() {
        Map<String, Object> r = call("list_available_ports", Map.of());
        int free = 0;
        for (Object so : MiniJson.list(r.get("stations"))) {
            free += (int) MiniJson.num(MiniJson.obj(so), "freeCount", 0);
        }
        assertEquals(4, free);
        Map<String, Object> best = MiniJson.obj(r.get("mostPowerfulFreePort"));
        assertEquals("Lac 2", MiniJson.str(best, "station"));
        assertEquals("P2", MiniJson.str(best, "port"));
        assertEquals(50.0, MiniJson.num(best, "powerKw", 0), 0.0001);
    }

    @Test
    void fullStationsAreReportedAsOccupiedAndQueueIsCounted() {
        fillAllPorts();
        svc.submit(veh("W-1", "standard"));
        Map<String, Object> r = call("list_available_ports", Map.of());
        assertTrue(MiniJson.list(r.get("stationsWithFreePorts")).isEmpty());
        assertNull(r.get("mostPowerfulFreePort"));
        Map<String, Object> q = call("get_queue", Map.of());
        assertEquals(1.0, MiniJson.num(q, "waitingCount", 0), 0.0001);
        assertTrue(MiniJson.str(q, "waitTimeEstimate").startsWith("Not available"));
        assertTrue(MiniJson.str(call("recommend_port", Map.of()), "reason").contains("queue"));
    }

    @Test
    void recommendationIsCappedByVehiclePower() {
        Map<String, Object> r = call("recommend_port", args("max_kw", 11));
        Map<String, Object> top = MiniJson.obj(r.get("recommended"));
        assertEquals(11.0, MiniJson.num(top, "effectiveKw", 0), 0.0001);
        assertTrue(MiniJson.num(top, "powerKw", 0) > 11);
        assertTrue(MiniJson.str(r, "reason").contains("vehicle is the limit"));
    }

    @Test
    void recommendationPicksFastestPortWhenVehicleCanUseIt() {
        Map<String, Object> r = call("recommend_port", args("max_kw", 150));
        Map<String, Object> top = MiniJson.obj(r.get("recommended"));
        assertEquals("P2", MiniJson.str(top, "port"));
        assertEquals(50.0, MiniJson.num(top, "effectiveKw", 0), 0.0001);
        assertFalse(MiniJson.str(r, "reason").contains("vehicle is the limit"));
        assertEquals(4, MiniJson.list(r.get("rankedFreePorts")).size());
    }

    @Test
    void recommendationUsesAnExistingVehiclesPowerLimit() {
        svc.submit(veh("REC-1", "standard")); // maxkw 50
        Map<String, Object> r = call("recommend_port", args("vehicle", "REC-1"));
        assertEquals(50.0, MiniJson.num(r, "vehicleMaxKw", 0), 0.0001);
    }

    @Test
    void recommendationWithoutVehiclePowerSaysSo() {
        Map<String, Object> r = call("recommend_port", Map.of());
        assertEquals(Boolean.FALSE, r.get("vehicleMaxKwKnown"));
        assertEquals(50.0, MiniJson.num(MiniJson.obj(r.get("recommended")), "effectiveKw", 0), 0.0001);
        assertTrue(call("recommend_port", args("vehicle", "NOPE")).containsKey("error"));
    }

    @Test
    void missingInformationIsReportedAndNothingIsStaged() {
        Map<String, Object> r = call("propose_charging_request", args("model", "Renault Zoe", "current_percent", 20, "target_percent", 90));
        assertEquals("MISSING_INFO", r.get("status"));
        List<Object> missing = MiniJson.list(r.get("missing"));
        assertTrue(missing.contains("licence plate"));
        assertTrue(missing.contains("battery capacity in kWh"));
        assertTrue(missing.contains("maximum charging power in kW"));
        assertNull(s.pending);
        assertEquals(0, vehicleCount());
    }

    @Test
    void invalidValuesAreRejectedBeforeStaging() {
        Map<String, Object> a = fullRequest("Z-1");
        a.put("target_percent", 10);
        assertEquals("INVALID", call("propose_charging_request", a).get("status"));
        a = fullRequest("Z-1");
        a.put("current_percent", 120);
        assertEquals("INVALID", call("propose_charging_request", a).get("status"));
        a = fullRequest("Z-1");
        a.put("priority", "vip");
        assertEquals("INVALID", call("propose_charging_request", a).get("status"));
        a = fullRequest("Z-1");
        a.put("max_charge_kw", -5);
        assertEquals("INVALID", call("propose_charging_request", a).get("status"));
        assertNull(s.pending);
        assertTrue(call("propose_charging_request", args("battery_kwh", "abc")).containsKey("error"));
    }

    @Test
    void duplicateActivePlateIsRejected() {
        svc.submit(veh("DUP-1", "standard"));
        Map<String, Object> r = call("propose_charging_request", fullRequest("dup-1"));
        assertEquals("INVALID", r.get("status"));
        assertNull(s.pending);
    }

    @Test
    void validRequestIsStagedNotSubmittedThenExecutedOnConfirm() {
        Map<String, Object> r = call("propose_charging_request", fullRequest("Z-1"));
        assertEquals("AWAITING_CONFIRMATION", r.get("status"));
        assertNotNull(s.pending);
        assertEquals("SUBMIT", s.pending.type());
        assertEquals(0, vehicleCount());
        assertEquals("60.0", s.pending.params().get("cap"));
        assertEquals("12.0", s.pending.params().get("charge"));
        assertEquals("54.0", s.pending.params().get("target"));
        assertTrue(s.pending.summary().contains("20% to 90%"));

        Tools.Outcome o = tools.execute(s.pending, s, false);
        assertTrue(o.ok());
        assertTrue(o.createdVehicleId().matches("V\\d+"));
        assertEquals(1, vehicleCount());
        assertTrue(s.owned.containsKey(o.createdVehicleId()));
        assertTrue(o.message().contains("charging at"));
    }

    @Test
    void myRequestsShowProgressFromTheBackend() {
        call("propose_charging_request", fullRequest("Z-1"));
        tools.execute(s.pending, s, false);
        svc.advance(10);
        Map<String, Object> v = MiniJson.obj(MiniJson.list(call("get_my_requests", Map.of()).get("requests")).get(0));
        assertEquals("CHARGING", v.get("state"));
        assertTrue(MiniJson.num(v, "batteryPercent", 0) > 20);
        assertTrue(MiniJson.num(v, "energyDeliveredKwh", 0) > 0);
        assertTrue(MiniJson.num(v, "etaMinutes", 0) > 0);
    }

    @Test
    void cancelNeedsAnOwnedActiveRequest() {
        assertEquals("NOTHING_TO_CANCEL", call("propose_cancel", Map.of()).get("status"));
        svc.submit(veh("OTHER-1", "standard")); // not made in this chat
        assertEquals("NOTHING_TO_CANCEL", call("propose_cancel", Map.of()).get("status"));
        assertEquals("NOT_FOUND", call("propose_cancel", args("vehicle", "V1")).get("status"));
        assertNull(s.pending);
    }

    @Test
    void cancelIsStagedThenExecuted() {
        call("propose_charging_request", fullRequest("Z-1"));
        String id = tools.execute(s.pending, s, false).createdVehicleId();
        s.pending = null;
        Map<String, Object> r = call("propose_cancel", Map.of());
        assertEquals("AWAITING_CONFIRMATION", r.get("status"));
        assertEquals("CANCEL", s.pending.type());
        assertTrue(tools.state().toString().contains("CHARGING"));
        Tools.Outcome o = tools.execute(s.pending, s, false);
        assertTrue(o.ok());
        assertEquals("CANCELLED", MiniJson.str(MiniJson.obj(MiniJson.list(tools.state().get("vehicles")).get(0)), "state"));
        assertFalse(tools.execute(new PendingAction("x", "CANCEL", Map.of("vehicleId", id), "c", false, 0), s, false).ok());
    }

    @Test
    void severalActiveRequestsAskWhichOne() {
        for (String p : new String[] {"A-1", "A-2"}) {
            call("propose_charging_request", fullRequest(p));
            tools.execute(s.pending, s, false);
        }
        Map<String, Object> r = call("propose_cancel", Map.of());
        assertEquals("CHOOSE", r.get("status"));
        assertEquals(2, MiniJson.list(r.get("activeRequests")).size());
        assertEquals("AWAITING_CONFIRMATION", call("propose_cancel", args("vehicle", "a-2")).get("status"));
    }

    @Test
    void adoptOnlyTakesExistingVehicleIds() {
        svc.submit(veh("ADOPT-1", "standard"));
        tools.adopt(s, List.of("V1", "bogus", "V999", "../etc"));
        assertEquals(1, s.owned.size());
        assertTrue(s.owned.containsKey("V1"));
    }

    @Test
    void staleOwnedIdsAreDroppedAfterReset() {
        call("propose_charging_request", fullRequest("Z-1"));
        tools.execute(s.pending, s, false);
        svc.reset();
        svc.submit(veh("SOMEONE-ELSE", "standard"));
        assertTrue(MiniJson.list(call("get_my_requests", Map.of()).get("requests")).isEmpty());
        assertTrue(s.owned.isEmpty());
    }

    @Test
    void adminToolsAreHiddenAndForbiddenForNormalUsers() {
        assertFalse(tools.specs(false).stream().anyMatch(t -> t.name().equals("propose_reset_simulation")));
        assertTrue(tools.specs(true).stream().anyMatch(t -> t.name().equals("propose_reset_simulation")));
        for (String t : new String[] {"propose_advance_time", "propose_set_strategy", "propose_add_demo_traffic", "propose_reset_simulation"}) {
            assertEquals("FORBIDDEN", call(t, args("minutes", 5, "strategy", "fcfs")).get("status"), t);
        }
        assertNull(s.pending);
    }

    @Test
    void adminActionsAreStagedValidatedAndRecheckedAtExecution() {
        Map<String, Object> r = tools.call("propose_reset_simulation", Map.of(), s, true);
        assertEquals("AWAITING_CONFIRMATION", r.get("status"));
        assertFalse(tools.execute(s.pending, s, false).ok());

        assertTrue(tools.call("propose_advance_time", args("minutes", 0), s, true).containsKey("error"));
        assertTrue(tools.call("propose_advance_time", args("minutes", 5000), s, true).containsKey("error"));
        assertTrue(tools.call("propose_set_strategy", args("strategy", "lifo"), s, true).containsKey("error"));

        tools.call("propose_advance_time", args("minutes", 30), s, true);
        Tools.Outcome o = tools.execute(s.pending, s, true);
        assertTrue(o.ok());
        assertTrue(o.message().contains("advanced by 30"));

        tools.call("propose_set_strategy", args("strategy", "fcfs"), s, true);
        assertTrue(tools.execute(s.pending, s, true).ok());
    }

    @Test
    void explainOrderUsesPriorityUnderPriorityStrategy() {
        svc.setStrategy("priority");
        fillAllPorts();
        svc.submit(veh("LOW-1", "standard"));
        svc.advance(1);
        svc.submit(veh("HIGH-1", "emergency"));
        Map<String, Object> r = call("explain_order", args("vehicle_a", "HIGH-1", "vehicle_b", "LOW-1"));
        assertEquals("vehicleA", r.get("servedFirstUnderCurrentRule"));
        assertTrue(MiniJson.str(r, "basis").contains("EMERGENCY"));
    }

    @Test
    void explainOrderUsesArrivalUnderFcfs() {
        svc.setStrategy("fcfs");
        fillAllPorts();
        svc.submit(veh("LOW-1", "standard"));
        svc.advance(1);
        svc.submit(veh("HIGH-1", "emergency"));
        Map<String, Object> r = call("explain_order", args("vehicle_a", "HIGH-1", "vehicle_b", "LOW-1"));
        assertEquals("vehicleB", r.get("servedFirstUnderCurrentRule"));
        assertTrue(MiniJson.str(r, "basis").contains("First Come First Served"));
        assertTrue(call("explain_order", args("vehicle_a", "HIGH-1")).containsKey("note"));
    }

    @Test
    void strategiesDescribeBothRulesAndTheActiveOne() {
        Map<String, Object> r = call("explain_strategies", Map.of());
        assertEquals(2, MiniJson.list(r.get("strategies")).size());
        assertFalse(MiniJson.str(r, "activeStrategy").isEmpty());
    }

    @Test
    void simulationSummaryNamesBusiestStationOnlyWhenThereIsData() {
        assertTrue(MiniJson.list(call("get_simulation_summary", Map.of()).get("busiestByBusyMinutes")).isEmpty());
        svc.submit(veh("S-1", "standard"));
        svc.advance(900);
        Map<String, Object> r = call("get_simulation_summary", Map.of());
        assertEquals(List.of("Lac 2"), MiniJson.list(r.get("busiestByBusyMinutes")));
        assertTrue(MiniJson.str(r, "caveat").contains("finished"));
    }

    @Test
    void unknownToolAndBadVehicleReturnErrors() {
        assertTrue(call("drop_database", Map.of()).containsKey("error"));
        assertTrue(call("get_vehicle_status", args("vehicle", "V404")).containsKey("error"));
        assertTrue(call("get_overview", null).containsKey("clock"));
    }
}
