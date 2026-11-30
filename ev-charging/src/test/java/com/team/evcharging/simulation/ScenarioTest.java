package com.team.evcharging.simulation;

import static org.junit.jupiter.api.Assertions.*;

import com.team.evcharging.session.ChargingSession;
import com.team.evcharging.strategy.FirstComeFirstServedStrategy;
import com.team.evcharging.strategy.PriorityBasedStrategy;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScenarioTest {
    private static List<String> order(ScenarioResult r) {
        return r.getSessions().stream().map(s -> s.getVehicle().getId()).toList();
    }

    private static List<Duration> mins(long... m) {
        return java.util.Arrays.stream(m).mapToObj(Duration::ofMinutes).toList();
    }

    private static boolean logHas(ScenarioResult r, String text) {
        return r.getEventLog().stream().anyMatch(l -> l.contains(text));
    }

    @Test
    void portContention_secondVehicleWaitsThenIsAssigned() {
        ScenarioResult r = new PortContentionScenario(false).run();

        assertEquals(List.of("V1", "V2"), order(r));
        assertEquals(mins(0, 50), r.getWaitingTimes());             // V2: arrived 08:10, starts 09:00
        assertTrue(logHas(r, "WAITING V2"));
        ChargingSession second = r.getSessions().get(1);
        assertEquals(Scenario.START.plusMinutes(60), second.getStartTime());
        assertTrue(logHas(r, "ASSIGNED V2 -> P1 (waited 50 min)"));
    }

    @Test
    void reservationCancellation_waitingVehicleTakesThePort() {
        ScenarioResult r = new ReservationCancellationScenario(false).run();

        assertEquals(List.of("V2"), order(r));
        assertEquals(mins(10), r.getWaitingTimes());                // arrived 08:05, port freed 08:15
        assertTrue(logHas(r, "WAITING V2"));
        assertTrue(logHas(r, "CANCELLED reservation of V1"));
        assertEquals(Scenario.START.plusMinutes(15), r.getSessions().get(0).getStartTime());
    }

    @Test
    void fcfsAndPriorityGiveDifferentOutcomesOnSameInput() {
        StrategyComparisonScenario s = new StrategyComparisonScenario(false);
        ScenarioResult fcfs = s.runWith(new FirstComeFirstServedStrategy());
        ScenarioResult prio = s.runWith(new PriorityBasedStrategy());

        assertEquals(List.of("V1", "V2", "V3"), order(fcfs));
        assertEquals(mins(0, 55, 80), fcfs.getWaitingTimes());
        assertEquals(List.of("V1", "V3", "V2"), order(prio));       // emergency jumps the queue
        assertEquals(mins(0, 50, 115), prio.getWaitingTimes());
    }
}
