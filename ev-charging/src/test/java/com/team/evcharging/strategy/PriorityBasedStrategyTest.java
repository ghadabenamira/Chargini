
package com.team.evcharging.strategy;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.team.evcharging.vehicle.ElectricVehicle;
import com.team.evcharging.vehicle.PriorityLevel;
import com.team.evcharging.vehicle.Vehicle;

// Tests the Priority-Based charging strategy.
class PriorityBasedStrategyTest {

    // Creates a real vehicle so requests can be built in the tests.
    private Vehicle vehicle() {
        return new ElectricVehicle(
                "EV1", "TN-001", "Test Model", 60, 10, 50
        );
    }

    @Test
    void shouldSelectHighestPriorityRequest() {

        // Create requests with different priority levels.
        ChargingRequest standard =
                new ChargingRequest(vehicle(), 50, 1, PriorityLevel.STANDARD);

        ChargingRequest premium =
                new ChargingRequest(vehicle(), 50, 2, PriorityLevel.PREMIUM);

        ChargingRequest emergency =
                new ChargingRequest(vehicle(), 50, 3, PriorityLevel.EMERGENCY);

        // Put them in a list where the highest priority is last.
        List<ChargingRequest> waiting =
                Arrays.asList(standard, premium, emergency);

        PriorityBasedStrategy strategy = new PriorityBasedStrategy();

        // Emergency should be selected first.
        assertSame(emergency, strategy.selectNext(waiting, LocalDateTime.now()));
    }

    @Test
    void shouldUseArrivalTimeWhenPrioritiesAreEqual() {

        // Both requests have the same priority.
        ChargingRequest later =
                new ChargingRequest(vehicle(), 50, 10, PriorityLevel.PREMIUM);

        ChargingRequest earlier =
                new ChargingRequest(vehicle(), 50, 5, PriorityLevel.PREMIUM);

        List<ChargingRequest> waiting = Arrays.asList(later, earlier);

        PriorityBasedStrategy strategy = new PriorityBasedStrategy();

        // The earlier arrival should win the tie.
        assertSame(earlier, strategy.selectNext(waiting, LocalDateTime.now()));
    }

    @Test
    void shouldReturnNullWhenQueueIsEmpty() {

        PriorityBasedStrategy strategy = new PriorityBasedStrategy();

        assertNull(strategy.selectNext(List.of(), LocalDateTime.now()));
    }
}
