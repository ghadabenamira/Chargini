package com.team.evcharging.simulation;

import com.team.evcharging.infrastructure.ChargingStation;
import com.team.evcharging.strategy.FirstComeFirstServedStrategy;
import com.team.evcharging.vehicle.ElectricVehicle;
import com.team.evcharging.vehicle.PriorityLevel;
import java.util.List;

/** Scenario 1: two vehicles, one port. The second waits, then is assigned when the port frees. */
public class PortContentionScenario implements Scenario {
    private final boolean verbose;

    public PortContentionScenario() { this(true); }
    public PortContentionScenario(boolean verbose) { this.verbose = verbose; }

    @Override
    public String getName() { return "Scenario 1: port contention"; }

    @Override
    public ScenarioResult run() {
        ChargingStation station = new ChargingStation("S1", "Lac 2", "Tunis");
        station.addPort("P1", 22);
        Simulation sim = new Simulation(START, new FirstComeFirstServedStrategy(),
                List.of(station), verbose);
        // 44 kWh battery, 22 kW: 50% = 22 kWh = 60 min, 25% = 11 kWh = 30 min
                sim.addArrival(new ElectricVehicle("V1", "AA-111-TN", "Zoe", 44, 0, 22), 22, 0, PriorityLevel.STANDARD);
        sim.addArrival(new ElectricVehicle("V2", "BB-222-TN", "Leaf", 44, 0, 22), 11, 10, PriorityLevel.STANDARD);
        return sim.run();
    }
}
