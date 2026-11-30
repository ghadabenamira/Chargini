package com.team.evcharging.simulation;

import java.time.LocalDateTime;

/** A runnable demo: sets up data, runs the simulation, returns results. */
public interface Scenario {
    /** All scenarios start at this simulated time. */
    LocalDateTime START = LocalDateTime.of(2026, 12, 1, 8, 0);

    String getName();

    ScenarioResult run();
}
