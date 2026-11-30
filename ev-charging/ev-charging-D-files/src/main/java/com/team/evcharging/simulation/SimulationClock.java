package com.team.evcharging.simulation;

import java.time.LocalDateTime;

/** Simulated time. It only moves forward. */
public class SimulationClock {
    private LocalDateTime now;

    public SimulationClock(LocalDateTime start) {
        if (start == null) {
            throw new IllegalArgumentException("Start time is required");
        }
        this.now = start;
    }

    /** Moves time forward by the given minutes (must be > 0). */
    public void advance(long minutes) {
        if (minutes <= 0) {
            throw new IllegalArgumentException("Minutes must be > 0");
        }
        now = now.plusMinutes(minutes);
    }

    public LocalDateTime now() {
        return now;
    }
}
