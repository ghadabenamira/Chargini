package com.team.evcharging.report;

import static com.team.evcharging.TestDataFactory.*;
import static org.junit.jupiter.api.Assertions.*;

import com.team.evcharging.infrastructure.ChargingPort;
import com.team.evcharging.infrastructure.ChargingStation;
import com.team.evcharging.session.ChargingSession;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class UtilizationReportTest {
    private final ChargingStation station = station("S1", 22, 22);
    private final ChargingPort p1 = station.getPorts().get(0);
    private final ChargingPort p2 = station.getPorts().get(1);

    @Test
    void knownBusyMinutesMatchHandCalculation() {
        // 11 kWh at 22 kW = 30 busy minutes; window 60 minutes -> 50%.
        ChargingSession s = runOnPort(p1, emptyCar("A"), T0, 11);
        UtilizationReport r = new UtilizationReport(List.of(station), List.of(s),
                List.of(Duration.ofMinutes(10), Duration.ofMinutes(20)), Duration.ofMinutes(60));

        assertEquals(50, r.portUtilization(p1), 1e-6);
        assertEquals(0, r.portUtilization(p2), 1e-6);
        assertEquals(25, r.stationUtilization(station), 1e-6);   // 30 / (60 * 2 ports)
        assertEquals(15, r.averageWaitMinutes(), 1e-6);
        assertEquals(1, r.sessionCount());
        assertEquals(11, r.totalEnergyKwh(), 1e-6);
    }

    @Test
    void noSessionsGivesZeroWithoutDivisionError() {
        UtilizationReport r = new UtilizationReport(List.of(station), List.of(), List.of(),
                Duration.ofMinutes(60));

        assertEquals(0, r.portUtilization(p1), 1e-9);
        assertEquals(0, r.stationUtilization(station), 1e-9);
        assertEquals(0, r.averageWaitMinutes(), 1e-9);
        assertEquals(0, r.sessionCount());
        assertEquals(0, r.totalEnergyKwh(), 1e-9);
        assertDoesNotThrow(r::render);
    }

    @Test
    void zeroLengthWindowDoesNotDivideByZero() {
        runOnPort(p1, emptyCar("A"), T0, 11);
        UtilizationReport r = new UtilizationReport(List.of(station), List.of(), List.of(),
                Duration.ZERO);

        assertEquals(0, r.portUtilization(p1), 1e-9);
        assertEquals(0, r.stationUtilization(station), 1e-9);
    }
}
