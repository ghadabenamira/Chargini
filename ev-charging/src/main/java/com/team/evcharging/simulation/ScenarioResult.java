package com.team.evcharging.simulation;

import com.team.evcharging.infrastructure.ChargingStation;
import com.team.evcharging.session.ChargingSession;
import java.time.Duration;
import java.util.List;

/** What a scenario produces: log, finished sessions, waits, stations and the time window. */
public class ScenarioResult {
    private final List<String> eventLog;
    private final List<ChargingSession> sessions;
    private final List<Duration> waitingTimes;
    private final List<ChargingStation> stations;
    private final Duration window;

    public ScenarioResult(List<String> eventLog, List<ChargingSession> sessions,
                          List<Duration> waitingTimes, List<ChargingStation> stations,
                          Duration window) {
        this.eventLog = List.copyOf(eventLog);
        this.sessions = List.copyOf(sessions);
        this.waitingTimes = List.copyOf(waitingTimes);
        this.stations = List.copyOf(stations);
        this.window = window;
    }

    public List<String> getEventLog() { return eventLog; }
    public List<ChargingSession> getSessions() { return sessions; }
    public List<Duration> getWaitingTimes() { return waitingTimes; }
    public List<ChargingStation> getStations() { return stations; }
    public Duration getWindow() { return window; }
}
