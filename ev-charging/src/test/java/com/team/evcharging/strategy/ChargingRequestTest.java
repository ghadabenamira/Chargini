
package com.team.evcharging.strategy;

// Import JUnit assertions to verify expected results.
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.team.evcharging.vehicle.ElectricVehicle;
import com.team.evcharging.vehicle.PriorityLevel;
import com.team.evcharging.vehicle.Vehicle;

// Tests the constructor and validation rules of ChargingRequest.
class ChargingRequestTest {

    // Creates a valid electric vehicle for our tests.
    private Vehicle createVehicle() {
        return new ElectricVehicle(
            "EV1",
            "TN-001",
            "Test Model",
            60,     // Battery capacity: 60 kWh
            10,     // Current charge: 10 kWh
            50      // Maximum charging power: 50 kW
        );
    }

    @Test
    void shouldCreateValidChargingRequest() {

        // Create a request with valid information.
        ChargingRequest request = new ChargingRequest(
            createVehicle(),
            50,
            10,
            PriorityLevel.STANDARD
        );

        // Check that the request stores the correct information.
        assertNotNull(request);
        assertEquals(50, request.getTargetCharge());
        assertEquals(10, request.getArrivalTime());
        assertEquals(PriorityLevel.STANDARD, request.getPriorityLevel());
    }

    @Test
    void shouldRejectNullVehicle() {

        // A request cannot be created without a vehicle.
        assertThrows(IllegalArgumentException.class, () ->
            new ChargingRequest(
                null, 50, 10, PriorityLevel.STANDARD
            )
        );
    }

    @Test
    void shouldRejectNullPriorityLevel() {

        // A request must have a valid priority level.
        assertThrows(IllegalArgumentException.class, () ->
            new ChargingRequest(
                createVehicle(), 50, 10, null
            )
        );
    }

    @Test
    void shouldRejectZeroOrNegativeTargetCharge() {

        // The target charge must be greater than zero.
        assertThrows(IllegalArgumentException.class, () ->
            new ChargingRequest(
                createVehicle(), 0, 10, PriorityLevel.STANDARD
            )
        );

        assertThrows(IllegalArgumentException.class, () ->
            new ChargingRequest(
                createVehicle(), -5, 10, PriorityLevel.STANDARD
            )
        );
    }

    @Test
    void shouldRejectTargetAboveBatteryCapacity() {

        // The target cannot exceed the vehicle's 60 kWh capacity.
        assertThrows(IllegalArgumentException.class, () ->
            new ChargingRequest(
                createVehicle(), 70, 10, PriorityLevel.STANDARD
            )
        );
    }

    @Test
    void shouldRejectNegativeArrivalTime() {

        // Arrival time cannot be negative.
        assertThrows(IllegalArgumentException.class, () ->
            new ChargingRequest(
                createVehicle(), 50, -1, PriorityLevel.STANDARD
            )
        );
    }
}
