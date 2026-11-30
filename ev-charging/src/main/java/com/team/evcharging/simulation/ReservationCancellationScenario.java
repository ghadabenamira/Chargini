package com.team.evcharging.simulation;

import com.team.evcharging.infrastructure.ChargingPort;
import com.team.evcharging.infrastructure.ChargingStation;
import com.team.evcharging.strategy.FirstComeFirstServedStrategy;
import com.team.evcharging.vehicle.ElectricVehicle;
import com.team.evcharging.vehicle.PriorityLevel;
import java.util.List;

/** Scenario 2: V1 reserves the only port, V2 waits, V1 cancels at minute 15, V2 takes the port. */
public class ReservationCancellationScenario implements Scenario {
    private final boolean verbose;

    public ReservationCancellationScenario() { this(true); }
    public ReservationCancellationScenario(boolean verbose) { this.verbose = verbose; }

    @Override
    public String getName() { return "Scenario 2: reservation cancellation"; }

    @Override
    public ScenarioResult run() {
        ChargingStation station = new ChargingStation("S1", "Lac 2", "Tunis");
        ChargingPort port = station.addPort("P1", 22);
        Simulation sim = new Simulation(START, new FirstComeFirstServedStrategy(),
                List.of(station), verbose);
        sim.reservePort(port, "V1");
                sim.addArrival(new ElectricVehicle("V2", "BB-222-TN", "Leaf", 44, 0, 22), 11, 5, PriorityLevel.STANDARD);
        sim.scheduleAction(15, () -> sim.cancelReservation(port, "V1"));
        return sim.run();
    }
}
