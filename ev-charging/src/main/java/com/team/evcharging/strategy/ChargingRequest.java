

package com.team.evcharging.strategy;

import com.team.evcharging.vehicle.Vehicle;
import com.team.evcharging.vehicle.PriorityLevel;

// Represents one vehicle's request to charge.
public class ChargingRequest {

    // The actual vehicle making the request.
    private final Vehicle vehicle;

    // The desired final battery charge, measured in kWh.
    private final double targetCharge;

    // Records when the request arrived.
    private final long arrivalTime;

    // The request's priority (Emergency, Premium or Standard).
    private final PriorityLevel priorityLevel;

    // Creates a new charging request.
    public ChargingRequest(Vehicle vehicle, double targetCharge,
                           long arrivalTime, PriorityLevel priorityLevel) {

        // Check that the required objects are provided.
        if (vehicle == null || priorityLevel == null) {
            throw new IllegalArgumentException(
                "Vehicle and priority level must not be null"
            );
        }

        // Target must be positive, finite and within battery capacity.
        if (!Double.isFinite(targetCharge)
                || targetCharge <= 0
                || targetCharge > vehicle.getBatteryCapacityKwh()) {
            throw new IllegalArgumentException(
                "Target charge must be greater than 0 and not exceed battery capacity"
            );
        }

        // Arrival time cannot be negative.
        if (arrivalTime < 0) {
            throw new IllegalArgumentException(
                "Arrival time cannot be negative"
            );
        }

        this.vehicle = vehicle;
        this.targetCharge = targetCharge;
        this.arrivalTime = arrivalTime;
        this.priorityLevel = priorityLevel;
    }

    // Returns the vehicle associated with this request.
    public Vehicle getVehicle() {
        return vehicle;
    }

    // Returns the requested final charge in kWh.
    public double getTargetCharge() {
        return targetCharge;
    }

    // Returns when the request arrived.
    public long getArrivalTime() {
        return arrivalTime;
    }

    // Returns the request's priority.
    public PriorityLevel getPriorityLevel() {
        return priorityLevel;
    }
}
