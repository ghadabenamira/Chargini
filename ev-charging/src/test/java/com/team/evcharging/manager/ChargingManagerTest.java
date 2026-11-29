
package com.team.evcharging.manager;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.team.evcharging.strategy.ChargingRequest;
import com.team.evcharging.strategy.FirstComeFirstServedStrategy;
import com.team.evcharging.strategy.PriorityBasedStrategy;
import com.team.evcharging.vehicle.ElectricVehicle;
import com.team.evcharging.vehicle.PriorityLevel;
import com.team.evcharging.vehicle.Vehicle;

// Tests the basic queue and strategy management operations.
class ChargingManagerTest {

    // Creates a real electric vehicle for our requests.
    private Vehicle vehicle() {
        return new ElectricVehicle(
                "EV1", "TN-001", "Test Model", 60, 10, 50
        );
    }

    // Creates a standard charging request.
    private ChargingRequest request(long arrival) {
        return new ChargingRequest(
                vehicle(), 50, arrival, PriorityLevel.STANDARD
        );
    }

    @Test
    void shouldAddRequestToWaitingQueue() {

        // Create a manager using the FCFS strategy.
        ChargingManager manager =
                new ChargingManager(new FirstComeFirstServedStrategy());

        ChargingRequest request = request(10);

        // Add the request to the manager.
        manager.addRequest(request);

        // Check that the request was added.
        assertEquals(1, manager.getWaitingCount());
        assertTrue(manager.getWaitingQueue().contains(request));
    }

    @Test
    void shouldProcessNextRequest() {

        ChargingManager manager =
                new ChargingManager(new FirstComeFirstServedStrategy());

        // Create two requests with different arrival times.
        ChargingRequest later = request(10);
        ChargingRequest earlier = request(5);

        manager.addRequest(later);
        manager.addRequest(earlier);

        // Process the next request.
        ChargingRequest selected = manager.processNextRequest();

        // FCFS should select the earlier request.
        assertSame(earlier, selected);

        // The selected request should be removed from the queue.
        assertEquals(1, manager.getWaitingCount());
        assertTrue(manager.getWaitingQueue().contains(later));
    }

    @Test
    void shouldAllowChangingStrategy() {

        ChargingManager manager =
                new ChargingManager(new FirstComeFirstServedStrategy());

        PriorityBasedStrategy priorityStrategy =
                new PriorityBasedStrategy();

        manager.setStrategy(priorityStrategy);

        assertSame(priorityStrategy, manager.getStrategy());
    }

    @Test
    void shouldRejectNullStrategy() {

        // A manager cannot operate without a strategy.
        assertThrows(IllegalArgumentException.class, () ->
                new ChargingManager(null)
        );
    }
}
