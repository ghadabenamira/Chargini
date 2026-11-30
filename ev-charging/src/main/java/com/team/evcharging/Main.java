package com.team.evcharging;

import com.team.evcharging.report.SessionReport;
import com.team.evcharging.report.UtilizationReport;
import com.team.evcharging.simulation.PortContentionScenario;
import com.team.evcharging.simulation.ReservationCancellationScenario;
import com.team.evcharging.simulation.Scenario;
import com.team.evcharging.simulation.ScenarioResult;
import com.team.evcharging.simulation.StrategyComparisonScenario;
import java.util.Scanner;

/** Console menu to run each scenario. */
public class Main {
    @SuppressWarnings("resource")
    public static void main(String[] args) {
        Scanner in = new Scanner(System.in);
        while (true) {
            System.out.println();
            System.out.println("EV Charging Simulation");
            System.out.println("1) Port contention");
            System.out.println("2) Reservation cancellation");
            System.out.println("3) FCFS vs priority");
            System.out.println("0) Exit");
            System.out.print("Choice: ");
            if (!in.hasNextLine()) {
                return;
            }
            Scenario scenario;
            switch (in.nextLine().trim()) {
                case "1" -> scenario = new PortContentionScenario();
                case "2" -> scenario = new ReservationCancellationScenario();
                case "3" -> scenario = new StrategyComparisonScenario();
                case "0" -> { return; }
                default -> { System.out.println("Unknown choice."); continue; }
            }
            System.out.println();
            System.out.println(scenario.getName());
            ScenarioResult r = scenario.run();
            System.out.println();
            System.out.print(new SessionReport(r.getSessions()).render());
            System.out.println();
            System.out.print(new UtilizationReport(r.getStations(), r.getSessions(),
                    r.getWaitingTimes(), r.getWindow()).render());
        }
    }
}
