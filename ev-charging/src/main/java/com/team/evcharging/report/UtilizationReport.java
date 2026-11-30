package com.team.evcharging.report;

import com.team.evcharging.infrastructure.ChargingPort;
import com.team.evcharging.infrastructure.ChargingStation;
import com.team.evcharging.session.ChargingSession;
import java.time.Duration;
import java.util.List;

/** Utilization = busyMinutes / totalMinutes, per port and per station. */
public class UtilizationReport {
    private final List<ChargingStation> stations;
    private final List<ChargingSession> sessions;
    private final List<Duration> waitingTimes;
    private final double totalMinutes;

    public UtilizationReport(List<ChargingStation> stations, List<ChargingSession> sessions,
                             List<Duration> waitingTimes, Duration window) {
        this.stations = List.copyOf(stations);
        this.sessions = List.copyOf(sessions);
        this.waitingTimes = List.copyOf(waitingTimes);
        this.totalMinutes = window.toSeconds() / 60.0;
    }

    /** Percentage 0-100; 0 if the window has no length. */
    public double portUtilization(ChargingPort port) {
        if (totalMinutes <= 0) {
            return 0;
        }
        double busy = port.getBusyMinutes();
        return busy / totalMinutes * 100.0;
    }

    public double stationUtilization(ChargingStation station) {
        List<ChargingPort> ports = station.getPorts();
        if (ports.isEmpty() || totalMinutes <= 0) {
            return 0;
        }
        double busy = 0;
        for (ChargingPort p : ports) {
            busy += p.getBusyMinutes();
        }
        return busy / (totalMinutes * ports.size()) * 100.0;
    }

    public double averageWaitMinutes() {
        if (waitingTimes.isEmpty()) {
            return 0;
        }
        double sum = 0;
        for (Duration d : waitingTimes) {
            sum += d.toSeconds() / 60.0;
        }
        return sum / waitingTimes.size();
    }

    public int sessionCount() { return sessions.size(); }

    public double totalEnergyKwh() {
        double sum = 0;
        for (ChargingSession s : sessions) {
            sum += s.getEnergyDelivered();
        }
        return sum;
    }

    public String render() {
        StringBuilder sb = new StringBuilder();
        for (ChargingStation st : stations) {
            sb.append(String.format("Station %s: %.1f%%%n", st.getId(), stationUtilization(st)));
            for (ChargingPort p : st.getPorts()) {
                sb.append(String.format("  Port %s (%.1f kW): %.1f%%%n",
                        p.getId(), p.getPowerKw(), portUtilization(p)));
            }
        }
        sb.append(String.format("Sessions: %d | Avg wait: %.1f min | Energy: %.2f kWh%n",
                sessionCount(), averageWaitMinutes(), totalEnergyKwh()));
        return sb.toString();
    }
}
