package com.team.evcharging.strategy;

import java.time.LocalDateTime;
import java.util.List;

// Selects charging requests according to their priority.
// Higher-priority requests are processed before lower-priority ones.
public class PriorityBasedStrategy implements ChargingStrategy {

    // Finds the highest-priority request in the waiting queue.
    @Override
    public ChargingRequest selectNext(List<ChargingRequest> waiting,
                                      LocalDateTime now) {

        // If the queue is empty, there is nothing to select.
        if (waiting == null || waiting.isEmpty()) {
            return null;
        }

        // Initially, no request has been selected.
        ChargingRequest selected = null;

        // Examine every request in the waiting queue.
        for (ChargingRequest request : waiting) {

            // Ignore null entries in the queue.
            if (request == null) {
                continue;
            }

            // Select the first valid request.
            if (selected == null) {
                selected = request;
                continue;
            }

            // Compare priorities: PREMIUM > STANDARD (based on PriorityLevel weights).
            // The weight comes directly from the PriorityLevel enum,
            // so no String comparison is needed any more.
            int currentPriority = request.getPriorityLevel().getWeight();
            int selectedPriority = selected.getPriorityLevel().getWeight();

            // A higher priority value means this request comes first.
            if (currentPriority > selectedPriority) {
                selected = request;
            }

            // If priorities are equal, choose the earlier arrival.
            else if (currentPriority == selectedPriority
                    && request.getArrivalTime() < selected.getArrivalTime()) {
                selected = request;
            }
        }

        // Return the best request found.
        return selected;
    }

    // Returns the strategy's name.
    @Override
    public String getName() {
        return "Priority-Based Strategy";
    }
}
