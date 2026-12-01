package com.team.evcharging.api;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

class ChargingServiceTest {
    private static Map<String, String> vehicle(String plate) {
        return Json.parseFlat("{\"plate\":\"" + plate + "\",\"cap\":60,\"charge\":12,"
                + "\"maxkw\":50,\"target\":54,\"priority\":\"standard\"}");
    }

    private static int count(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    @Test
    void assignsTheFastestFreePortFirst() {
        ChargingService svc = new ChargingService();
        String r = svc.submit(vehicle("A-1"));
        assertTrue(r.contains("\"state\":\"CHARGING\""));
        assertTrue(r.contains("\"station\":\"Lac 2\""));
        assertTrue(r.contains("\"port\":\"P2\""));
    }

    @Test
    void queuesWhenFullThenAssignsAfterTimeAdvances() {
        ChargingService svc = new ChargingService();
        for (int i = 1; i <= 4; i++) {
            assertTrue(svc.submit(vehicle("C-" + i)).contains("\"state\":\"CHARGING\""));
        }
        String waiting = svc.submit(vehicle("C-5"));
        assertTrue(waiting.contains("\"state\":\"WAITING\""));
        assertTrue(waiting.contains("\"position\":1"));

        String end = svc.advance(900);
        assertEquals(5, count(end, "\"state\":\"DONE\""));
        assertEquals(0, count(end, "\"state\":\"WAITING\""));
    }

    @Test
    void invalidInputIsRejected() {
        ChargingService svc = new ChargingService();
        assertThrows(IllegalArgumentException.class, () -> svc.submit(Json.parseFlat("{\"plate\":\"\"}")));
        assertThrows(IllegalArgumentException.class, () -> svc.advance(0));
        Map<String, String> bad = vehicle("B-1");
        bad.put("target", "99");
        assertThrows(IllegalArgumentException.class, () -> svc.submit(bad));
    }

    @Test
    void cancellingFreesThePort() {
        ChargingService svc = new ChargingService();
        String id = svc.submit(vehicle("D-1")).split("\"vehicleId\":\"")[1].split("\"")[0];
        String after = svc.cancel(id);
        assertTrue(after.contains("\"state\":\"CANCELLED\""));
        assertEquals(0, count(after, "\"status\":\"OCCUPIED\""));
    }
}
