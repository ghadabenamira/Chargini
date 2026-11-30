package com.team.evcharging.simulation;

import com.team.evcharging.infrastructure.ChargingStation;
import com.team.evcharging.report.UtilizationReport;
import com.team.evcharging.strategy.ChargingStrategy;
import com.team.evcharging.strategy.FirstComeFirstServedStrategy;
import com.team.evcharging.strategy.PriorityBasedStrategy;
import com.team.evcharging.vehicle.ElectricVehicle;
import com.team.evcharging.vehicle.PriorityLevel;
import java.util.ArrayList;
import java.util.List;

/** Scenario 3: identical input run under FCFS and priority, giving different outcomes. */
public class StrategyComparisonScenario implements Scenario {
    private final boolean verbose;
    private ScenarioResult fcfs;
    private ScenarioResult priority;

    public StrategyComparisonScenario() { this(true); }
    public StrategyComparisonScenario(boolean verbose) { this.verbose = verbose; }

    @Override
    public String getName() { return "Scenario 3: FCFS vs priority"; }

    /** Same input every time: V1 occupies the port; V2 (standard) then V3 (emergency) queue up. */
    public ScenarioResult runWith(ChargingStrategy strategy) {
        ChargingStation station = new ChargingStation("S1", "Lac 2", "Tunis");
        station.addPort("P1", 22);
        Simulation sim = new Simulation(START, strategy, List.of(station), verbose);
                sim.addArrival(new ElectricVehicle("V1", "AA-111-TN", "Zoe", 44, 0, 22), 22, 0, PriorityLevel.STANDARD);
        sim.addArrival(new ElectricVehicle("V2", "BB-222-TN", "Leaf", 44, 0, 22), 11, 5, PriorityLevel.STANDARD);
        sim.addArrival(new ElectricVehicle("V3", "CC-333-TN", "Kona", 44, 0, 22), 22, 10, PriorityLevel.EMERGENCY);
        return sim.run();
    }

    @Override
    public ScenarioResult run() {
        ChargingStrategy a = new FirstComeFirstServedStrategy();
        ChargingStrategy b = new PriorityBasedStrategy();
        if (verbose) System.out.println("=== " + a.getName() + " ===");
        fcfs = runWith(a);
        if (verbose) System.out.println("=== " + b.getName() + " ===");
        priority = runWith(b);

        List<String> log = new ArrayList<>();
        log.add("=== " + a.getName() + " ===");
        log.addAll(fcfs.getEventLog());
        log.add("=== " + b.getName() + " ===");
        log.addAll(priority.getEventLog());
        log.add(String.format("Average wait: FCFS %.1f min vs Priority %.1f min",
                avgWait(fcfs), avgWait(priority)));
        if (verbose) System.out.println(log.get(log.size() - 1));
        return new ScenarioResult(log, priority.getSessions(), priority.getWaitingTimes(),
                priority.getStations(), priority.getWindow());
    }

    public ScenarioResult getFcfsResult() { return fcfs; }
    public ScenarioResult getPriorityResult() { return priority; }

    private double avgWait(ScenarioResult r) {
        return new UtilizationReport(r.getStations(), r.getSessions(),
                r.getWaitingTimes(), r.getWindow()).averageWaitMinutes();
    }
}
