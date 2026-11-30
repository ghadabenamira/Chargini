package com.team.evcharging;

import com.team.evcharging.infrastructure.ChargingPort;
import com.team.evcharging.infrastructure.ChargingStation;
import com.team.evcharging.session.ChargingSession;
import com.team.evcharging.session.PortInfo;
import com.team.evcharging.vehicle.ElectricVehicle;
import java.time.LocalDateTime;

/** Shared sample data for tests. */
public final class TestDataFactory {
    public static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 1, 8, 0);

    private TestDataFactory() { }

    public static ElectricVehicle vehicle(String id, double capacityKwh,
                                          double chargeKwh, double maxPowerKw) {
        return new ElectricVehicle(id, "PLATE-" + id, "TestCar", capacityKwh, chargeKwh, maxPowerKw);
    }

    /** 60 kWh battery, empty, accepts up to 22 kW. */
    public static ElectricVehicle emptyCar(String id) {
        return vehicle(id, 60, 0, 22);
    }

    /** Lightweight port for session-only tests. */
    public static PortInfo port(double powerKw) {
        return () -> powerKw;
    }

    /** Station with one port per given power (ids P1, P2, ...). */
    public static ChargingStation station(String id, double... portPowersKw) {
        ChargingStation s = new ChargingStation(id, "Test station", "Tunis");
        for (int i = 0; i < portPowersKw.length; i++) {
            s.addPort("P" + (i + 1), portPowersKw[i]);
        }
        return s;
    }

    /** Occupies the port, charges to the target, releases the port (so busy minutes are recorded). */
    public static ChargingSession runOnPort(ChargingPort port, ElectricVehicle v,
                                            LocalDateTime start, double targetKwh) {
        ChargingSession s = new ChargingSession(v, port, start, targetKwh);
        port.occupy(s);
        s.tick(1000);
        port.release();
        return s;
    }
}
