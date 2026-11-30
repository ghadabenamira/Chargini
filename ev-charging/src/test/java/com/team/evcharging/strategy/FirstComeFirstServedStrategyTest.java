
package com.team.evcharging.strategy;

// Import assertions such as assertSame() and assertNull().
import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

// Import the vehicle classes used to create charging requests.
import com.team.evcharging.vehicle.ElectricVehicle;
import com.team.evcharging.vehicle.PriorityLevel;
import com.team.evcharging.vehicle.Vehicle;

// Tests the First Come, First Served (FCFS) strategy.
// FCFS selects the request that arrived earliest.
class FirstComeFirstServedStrategyTest {

    // Creates a sample electric vehicle for our test requests.
    private Vehicle createVehicle() {
        return new ElectricVehicle(
            "EV1",              // Unique vehicle ID
            "TN-001",           // License plate
            "Test Model",       // Vehicle model
            60,                 // Battery capacity in kWh
            10,                 // Current battery charge in kWh
            50                  // Maximum charging power in kW
        );
    }

    // Creates a charging request with a specific arrival time.
    // All requests use the same vehicle specifications and standard priority.
    private ChargingRequest createRequest(long arrivalTime) {
        return new ChargingRequest(
            createVehicle(),
            50,                         // Target charge in kWh
            arrivalTime,                // Arrival time used by the FCFS strategy
            PriorityLevel.STANDARD      // Priority level
        );
    }

    @Test
    void shouldSelectEarliestRequest() {

        // Create three requests with different arrival times.
        ChargingRequest requestA = createRequest(10);
        ChargingRequest requestB = createRequest(5);
        ChargingRequest requestC = createRequest(8);

        // Add the requests to a list in a deliberately unordered sequence.
        List<ChargingRequest> waiting =
            Arrays.asList(requestA, requestB, requestC);

        // Create an instance of the FCFS strategy.
        FirstComeFirstServedStrategy strategy =
            new FirstComeFirstServedStrategy();

        // Ask the strategy to select the next request.
        ChargingRequest selected =
            strategy.selectNext(waiting, LocalDateTime.now());

        // Request B arrived at time 5, earlier than the others.
        // assertSame checks that the exact same request object was selected.
        assertSame(requestB, selected);
    }

    @Test
    void shouldReturnNullWhenQueueIsEmpty() {

        // Create the FCFS strategy.
        FirstComeFirstServedStrategy strategy =
            new FirstComeFirstServedStrategy();

        // An empty waiting list has no request to select.
        // Therefore, the strategy should return null.
        assertNull(strategy.selectNext(
            List.of(), LocalDateTime.now()
        ));
    }
}
