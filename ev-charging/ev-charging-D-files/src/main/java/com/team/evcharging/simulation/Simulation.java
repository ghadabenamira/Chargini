package com.team.evcharging.simulation;

import com.team.evcharging.infrastructure.ChargingPort;
import com.team.evcharging.infrastructure.ChargingStation;
import com.team.evcharging.manager.ChargingManager;
import com.team.evcharging.session.ChargingSession;
import com.team.evcharging.strategy.ChargingRequest;
import com.team.evcharging.strategy.ChargingStrategy;
import com.team.evcharging.vehicle.PriorityLevel;
import com.team.evcharging.vehicle.Vehicle;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Main loop. Steps the clock one minute at a time: releases arrivals, assigns
 * waiting vehicles to free ports (the strategy picks who is next), charges
 * active sessions and frees ports on completion.
 *
 * TODO(C): once ChargingManager.advance(now, minutes) exists, move the
 * assign/tick/complete steps there and call it from run().
 */
public class Simulation {
    private static final long MAX_MINUTES = 24 * 60;
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final SimulationClock clock;
    private final LocalDateTime start;
    private final ChargingManager manager;
    private final List<ChargingStation> stations;
    private final boolean verbose;

    private final List<String> log = new ArrayList<>();
    private final List<ChargingSession> finished = new ArrayList<>();
    private final List<Duration> waits = new ArrayList<>();
    private final List<ChargingRequest> pending = new ArrayList<>();
    private final Map<Long, List<Runnable>> actions = new TreeMap<>();
    private final Set<ChargingRequest> announced = new HashSet<>();
    private final Map<ChargingPort, ChargingSession> active = new LinkedHashMap<>();

    public Simulation(LocalDateTime start, ChargingStrategy strategy,
                      List<ChargingStation> stations, boolean verbose) {
        this.start = start;
        this.clock = new SimulationClock(start);
        this.manager = new ChargingManager(strategy);
        this.stations = List.copyOf(stations);
        this.verbose = verbose;
    }

    /** Schedules a vehicle to arrive at the given minute after the start. */
    public void addArrival(Vehicle vehicle, double targetPercent, long minute, PriorityLevel priority) {
        pending.add(new ChargingRequest(vehicle, targetPercent, minute, priority));
    }

    /** Schedules something (for example a cancellation) at a minute after the start. */
    public void scheduleAction(long minute, Runnable action) {
        actions.computeIfAbsent(minute, k -> new ArrayList<>()).add(action);
    }

    public void reservePort(ChargingPort port, String vehicleLabel) {
        port.markReserved();
        log("RESERVED " + port.getId() + " for " + vehicleLabel);
    }

    /** Frees a reserved port (RESERVED -> AVAILABLE). */
    public void cancelReservation(ChargingPort port, String vehicleLabel) {
        port.clearReserved();
        log("CANCELLED reservation of " + vehicleLabel + " on " + port.getId());
    }

    public SimulationClock getClock() { return clock; }

    public ScenarioResult run() {
        long elapsed = 0;
        while (elapsed < MAX_MINUTES && !isIdle(elapsed)) {
            runActions(elapsed);
            releaseArrivals(elapsed);
            assign();
            announceWaiting();
            for (ChargingSession s : active.values()) {
                s.tick(1);
            }
            clock.advance(1);
            elapsed++;
            collectCompleted();
        }
        return new ScenarioResult(log, finished, waits, stations,
                Duration.between(start, clock.now()));
    }

    private boolean isIdle(long elapsed) {
        boolean futureActions = actions.keySet().stream().anyMatch(k -> k >= elapsed);
        return pending.isEmpty() && manager.getWaitingCount() == 0
                && active.isEmpty() && !futureActions;
    }

    private void runActions(long elapsed) {
        List<Runnable> due = actions.remove(elapsed);
        if (due != null) {
            due.forEach(Runnable::run);
        }
    }

    private void releaseArrivals(long elapsed) {
        for (ChargingRequest r : new ArrayList<>(pending)) {
            if (r.getArrivalTime() <= elapsed) {
                pending.remove(r);
                manager.addRequest(r);
                log(String.format("ARRIVAL %s (%s, target %.0f%%)",
                        label(r), r.getPriorityLevel(), r.getTargetCharge()));
            }
        }
    }

    private void assign() {
        while (manager.getWaitingCount() > 0) {
            ChargingPort port = findFreePort();
            if (port == null) {
                return;
            }
            ChargingRequest r = manager.processNextRequest();
            if (r == null) {
                return;
            }
            Vehicle v = (Vehicle) r.getVehicle();
            double targetKwh = r.getTargetCharge() / 100.0 * v.getBatteryCapacityKwh();
            ChargingSession s = new ChargingSession(v, port, clock.now(), targetKwh);
            port.occupy(s);
            active.put(port, s);
            Duration wait = Duration.between(start.plusMinutes(r.getArrivalTime()), clock.now());
            waits.add(wait);
            log(String.format("ASSIGNED %s -> %s (waited %d min)",
                    label(r), port.getId(), wait.toMinutes()));
        }
    }

    private void announceWaiting() {
        for (ChargingRequest r : manager.getWaitingQueue()) {
            if (announced.add(r)) {
                log(String.format("WAITING %s (no free port, queue=%d)",
                        label(r), manager.getWaitingCount()));
            }
        }
    }

    private void collectCompleted() {
        for (Map.Entry<ChargingPort, ChargingSession> e : new ArrayList<>(active.entrySet())) {
            ChargingSession s = e.getValue();
            if (s.isComplete()) {
                e.getKey().release();
                active.remove(e.getKey());
                finished.add(s);
                log(String.format("COMPLETED %s on %s (%.2f kWh)",
                        s.getVehicle().getId(), e.getKey().getId(), s.getEnergyDelivered()));
            }
        }
    }

    private ChargingPort findFreePort() {
        for (ChargingStation st : stations) {
            List<ChargingPort> free = st.getAvailablePorts();
            if (!free.isEmpty()) {
                return free.get(0);
            }
        }
        return null;
    }

    private String label(ChargingRequest r) {
        return ((Vehicle) r.getVehicle()).getId();
    }

    private void log(String message) {
        String line = "[" + clock.now().format(FMT) + "] " + message;
        log.add(line);
        if (verbose) {
            System.out.println(line);
        }
    }
}
