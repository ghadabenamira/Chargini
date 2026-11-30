package com.team.evcharging.report;

import com.team.evcharging.infrastructure.ChargingPort;
import com.team.evcharging.session.ChargingSession;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Table of completed sessions. */
public class SessionReport {
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final List<ChargingSession> sessions;

    public SessionReport(List<ChargingSession> sessions) {
        this.sessions = List.copyOf(sessions);
    }

    public String render() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("%-24s %-6s %-6s %-6s %-11s %-8s%n",
                "Vehicle", "Port", "Start", "End", "Energy kWh", "Charge %"));
        for (ChargingSession s : sessions) {
            if (!s.isComplete()) {
                continue;
            }
            String port = (s.getPort() instanceof ChargingPort p)
                    ? p.getId() : String.format("%.0fkW", s.getPort().getPowerKw());
            sb.append(String.format("%-24s %-6s %-6s %-6s %-11.2f %-8.1f%n",
                    s.getVehicle(), port, s.getStartTime().format(FMT),
                    s.getEndTime().format(FMT), s.getEnergyDelivered(),
                    s.getVehicle().getStateOfCharge()));
        }
        return sb.toString();
    }
}
