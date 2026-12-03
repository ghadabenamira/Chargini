package com.team.evcharging.api;

import com.team.evcharging.infrastructure.ChargingPort;
import com.team.evcharging.infrastructure.ChargingStation;
import com.team.evcharging.infrastructure.PortStatus;
import com.team.evcharging.manager.ChargingManager;
import com.team.evcharging.session.ChargingSession;
import com.team.evcharging.strategy.ChargingRequest;
import com.team.evcharging.strategy.FirstComeFirstServedStrategy;
import com.team.evcharging.strategy.PriorityBasedStrategy;
import com.team.evcharging.vehicle.ElectricVehicle;
import com.team.evcharging.vehicle.PriorityLevel;
import com.team.evcharging.vehicle.Vehicle;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Backend logic for the web page. It uses the real project classes (stations, ports,
 * sessions, manager, strategies) and advances simulated time on request.
 */
public class ChargingService {
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 1, 8, 0);

    private record Done(long at, double kwh, String station, String port) { }

    private final List<ChargingStation> stations = new ArrayList<>();
    private final Map<String, Vehicle> vehicles = new LinkedHashMap<>();
    private final Map<String, String> states = new HashMap<>();
    private final Map<String, Done> done = new HashMap<>();
    private final Map<String, String> priorities = new HashMap<>();
    private final Map<String, Long> arrivals = new HashMap<>();
    /** Port a driver chose to reserve, as "station name|port id". Absent = any port. */
    private final Map<String, String> wanted = new HashMap<>();
    private final List<String> log = new ArrayList<>();
    private ChargingManager manager;
    private String strategyKey;
    private long minute;
    private int seq;

    public ChargingService() {
        reset();
    }

    public synchronized String reset() {
        stations.clear();
        vehicles.clear();
        states.clear();
        done.clear();
        priorities.clear();
        arrivals.clear();
        wanted.clear();
        log.clear();
        minute = 0;
        seq = 1;
        strategyKey = "fcfs";
        manager = new ChargingManager(new FirstComeFirstServedStrategy());
        ChargingStation s1 = new ChargingStation("S1", "Lac 2", "Tunis");
        s1.addPort("P1", 22);
        s1.addPort("P2", 50);
        s1.addPort("P3", 7.4);
        ChargingStation s2 = new ChargingStation("S2", "Centre-ville", "Tunis");
        s2.addPort("P1", 22);
        s2.addPort("P2", 11).setOutOfService();
        stations.add(s1);
        stations.add(s2);
        return stateJson();
    }

    public synchronized String setStrategy(String key) {
        if ("priority".equals(key)) {
            manager.setStrategy(new PriorityBasedStrategy());
            strategyKey = "priority";
        } else {
            manager.setStrategy(new FirstComeFirstServedStrategy());
            strategyKey = "fcfs";
        }
        return stateJson();
    }

    /** Registers a vehicle, then gives it the best free port or puts it in the queue. */
    public synchronized String submit(Map<String, String> p) {
        String want = null;
        String wantStation = p.get("station");
        String wantPort = p.get("port");
        if (wantStation != null && !wantStation.isBlank() && wantPort != null && !wantPort.isBlank()) {
            want = checkedPortKey(wantStation, wantPort);
        }
        String id = add(text(p, "plate"), p.getOrDefault("model", ""),
                number(p, "cap"), number(p, "charge"), number(p, "maxkw"),
                number(p, "target"), p.get("priority"), want);
        return vehicleJson(id, ordered());
    }

    /** Returns the key "station|port" for a port the driver may reserve, or throws if it does not exist or is out of service. */
    private String checkedPortKey(String stationName, String portId) {
        for (ChargingStation st : stations) {
            if (!st.getName().equals(stationName)) {
                continue;
            }
            for (ChargingPort port : st.getPorts()) {
                if (port.getId().equals(portId)) {
                    if (port.getStatus() == PortStatus.OUT_OF_SERVICE) {
                        throw new IllegalArgumentException("That port is out of service");
                    }
                    return st.getName() + "|" + port.getId();
                }
            }
        }
        throw new IllegalArgumentException("Unknown port");
    }

    private String keyOf(ChargingPort port) {
        ChargingStation st = stationOf(port);
        return (st == null ? "" : st.getName()) + "|" + port.getId();
    }

    public synchronized String demo() {
        add("DEMO-1", "Zoe", 52, 10, 50, 45, "standard");
        add("DEMO-2", "Leaf", 40, 5, 50, 35, "premium");
        add("DEMO-3", "Kona", 64, 12, 100, 60, "standard");
        add("DEMO-4", "ID.3", 58, 8, 120, 50, "emergency");
        add("DEMO-5", "Model 3", 75, 10, 170, 70, "standard");
        return stateJson();
    }

    public synchronized String advance(int minutes) {
        if (minutes < 1 || minutes > 1440) {
            throw new IllegalArgumentException("Minutes must be between 1 and 1440");
        }
        for (int i = 0; i < minutes; i++) {
            minute++;
            for (ChargingStation st : stations) {
                for (ChargingPort port : st.getPorts()) {
                    ChargingSession s = port.getCurrentSession();
                    if (s == null) {
                        continue;
                    }
                    s.tick(1);
                    if (s.isComplete()) {
                        port.release();
                        String id = s.getVehicle().getId();
                        states.put(id, "DONE");
                        done.put(id, new Done(minute, s.getEnergyDelivered(), st.getName(), port.getId()));
                        log(s.getVehicle().getLicensePlate() + " finished on " + st.getName() + ", " + port.getId());
                    }
                }
            }
            dispatch();
        }
        return stateJson();
    }

    public synchronized String cancel(String vehicleId) {
        String state = states.get(vehicleId);
        if ("WAITING".equals(state)) {
            List<ChargingRequest> keep = new ArrayList<>();
            while (manager.getWaitingCount() > 0) {
                ChargingRequest r = manager.processNextRequest();
                if (r == null) {
                    break;
                }
                if (!r.getVehicle().getId().equals(vehicleId)) {
                    keep.add(r);
                }
            }
            keep.forEach(manager::addRequest);
        } else if ("CHARGING".equals(state)) {
            for (ChargingStation st : stations) {
                for (ChargingPort port : st.getPorts()) {
                    ChargingSession s = port.getCurrentSession();
                    if (s != null && s.getVehicle().getId().equals(vehicleId)) {
                        s.stop();
                        port.release();
                    }
                }
            }
        } else {
            throw new IllegalArgumentException("Nothing to cancel for " + vehicleId);
        }
        states.put(vehicleId, "CANCELLED");
        log(vehicles.get(vehicleId).getLicensePlate() + " cancelled");
        dispatch();
        return stateJson();
    }

    private String add(String plate, String model, double cap, double charge,
                       double maxKw, double target, String priority) {
        return add(plate, model, cap, charge, maxKw, target, priority, null);
    }

    private String add(String plate, String model, double cap, double charge,
                       double maxKw, double target, String priority, String want) {
        String id = "V" + seq;
        Vehicle v = new ElectricVehicle(id, plate, model == null ? "" : model, cap, charge, maxKw);
        PriorityLevel level;
        try {
            level = PriorityLevel.valueOf((priority == null ? "STANDARD" : priority).toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Priority must be standard, premium or emergency");
        }
        if (!(target > charge)) {
            throw new IllegalArgumentException("Charge-to must be above the current charge");
        }
        ChargingRequest r = new ChargingRequest(v, target, minute, level);
        seq++;
        vehicles.put(id, v);
        states.put(id, "WAITING");
        priorities.put(id, level.name());
        arrivals.put(id, minute);
        if (want != null) {
            wanted.put(id, want);
        }
        manager.addRequest(r);
        log(plate + " arrived (" + level + ")");
        dispatch();
        return id;
    }

    private void dispatch() {
        // Drivers who reserved a specific port that is still busy wait here, so they do not
        // block everybody else, and are put back in the queue when this method ends.
        List<ChargingRequest> held = new ArrayList<>();
        try {
            while (manager.getWaitingCount() > 0) {
                List<ChargingPort> free = freePorts();
                if (free.isEmpty()) {
                    return;
                }
                ChargingRequest r = manager.processNextRequest();
                if (r == null) {
                    return;
                }
                Vehicle v = r.getVehicle();
                String want = wanted.get(v.getId());
                // Ports reserved by other waiting drivers are off limits to this one.
                Set<String> reserved = new HashSet<>();
                for (ChargingRequest w : manager.getWaitingQueue()) {
                    String k = wanted.get(w.getVehicle().getId());
                    if (k != null) {
                        reserved.add(k);
                    }
                }
                for (ChargingRequest h : held) {
                    String k = wanted.get(h.getVehicle().getId());
                    if (k != null) {
                        reserved.add(k);
                    }
                }
                ChargingPort best = null;
                for (ChargingPort p : free) {
                    String key = keyOf(p);
                    boolean allowed = want != null ? key.equals(want) : !reserved.contains(key);
                    if (allowed && (best == null || eff(p, v) > eff(best, v))) {
                        best = p;
                    }
                }
                if (best == null) {
                    held.add(r);
                    continue;
                }
                ChargingSession s = new ChargingSession(v, best, START.plusMinutes(minute), r.getTargetCharge());
                best.occupy(s);
                states.put(v.getId(), "CHARGING");
                log(v.getLicensePlate() + " started on " + stationOf(best).getName() + ", " + best.getId());
            }
        } finally {
            held.forEach(manager::addRequest);
        }
    }

    private List<ChargingPort> freePorts() {
        List<ChargingPort> free = new ArrayList<>();
        for (ChargingStation st : stations) {
            free.addAll(st.getAvailablePorts());
        }
        return free;
    }

    private ChargingStation stationOf(ChargingPort port) {
        for (ChargingStation st : stations) {
            if (st.getPorts().contains(port)) {
                return st;
            }
        }
        return null;
    }

    private static double eff(ChargingPort p, Vehicle v) {
        return Math.min(p.getPowerKw(), v.getMaxChargingPowerKw());
    }

    private static int eta(ChargingPort p, ChargingSession s) {
        double remaining = Math.max(0, s.getTargetChargeKwh() - s.getVehicle().getCurrentChargeKwh());
        return (int) Math.ceil(remaining / eff(p, s.getVehicle()) * 60);
    }

    /** Waiting requests in the order the active strategy would serve them. */
    private List<ChargingRequest> ordered() {
        List<ChargingRequest> copy = new ArrayList<>(manager.getWaitingQueue());
        List<ChargingRequest> out = new ArrayList<>();
        while (!copy.isEmpty()) {
            ChargingRequest r = manager.getStrategy().selectNext(copy, START.plusMinutes(minute));
            if (r == null) {
                break;
            }
            out.add(r);
            copy.remove(r);
        }
        return out;
    }

    private void log(String text) {
        log.add(0, START.plusMinutes(minute).toLocalTime() + "  " + text);
        while (log.size() > 30) {
            log.remove(log.size() - 1);
        }
    }

    private static String text(Map<String, String> p, String key) {
        String v = p.get(key);
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException("Missing field: " + key);
        }
        return v.trim();
    }

    private static double number(Map<String, String> p, String key) {
        try {
            return Double.parseDouble(text(p, key));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Field " + key + " must be a number");
        }
    }

    private String vehicleJson(String id, List<ChargingRequest> order) {
        Vehicle v = vehicles.get(id);
        String state = states.get(id);
        String station = null;
        String port = null;
        int etaMin = 0;
        double energy = 0;
        int position = 0;
        if ("CHARGING".equals(state)) {
            for (ChargingStation st : stations) {
                for (ChargingPort p : st.getPorts()) {
                    ChargingSession s = p.getCurrentSession();
                    if (s != null && s.getVehicle() == v) {
                        station = st.getName();
                        port = p.getId();
                        etaMin = eta(p, s);
                        energy = s.getEnergyDelivered();
                    }
                }
            }
        } else if ("WAITING".equals(state)) {
            for (int i = 0; i < order.size(); i++) {
                if (order.get(i).getVehicle() == v) {
                    position = i + 1;
                }
            }
        }
        Done d = done.get(id);
        if (d != null) {
            station = d.station();
            port = d.port();
        }
        return "{\"vehicleId\":" + Json.q(id) + ",\"plate\":" + Json.q(v.getLicensePlate())
                + ",\"model\":" + Json.q(v.getModel()) + ",\"state\":" + Json.q(state)
                + ",\"station\":" + Json.q(station) + ",\"port\":" + Json.q(port)
                + ",\"percent\":" + Math.round(v.getStateOfCharge()) + ",\"etaMinutes\":" + etaMin
                + ",\"position\":" + position
                + ",\"finishedAt\":" + Json.q(d == null ? null : START.plusMinutes(d.at()).toLocalTime().toString())
                + ",\"kwh\":" + Json.num(d == null ? energy : d.kwh())
                + ",\"priority\":" + Json.q(priorities.get(id))
                + ",\"arrival\":" + arrivals.getOrDefault(id, 0L)
                + ",\"arrivalTime\":" + Json.q(START.plusMinutes(arrivals.getOrDefault(id, 0L)).toLocalTime().toString())
                + ",\"maxKw\":" + Json.num(v.getMaxChargingPowerKw())
                + ",\"capacityKwh\":" + Json.num(v.getBatteryCapacityKwh())
                + ",\"wants\":" + Json.q(wanted.get(id)) + "}";
    }

    public synchronized String stateJson() {
        List<ChargingRequest> order = ordered();
        StringBuilder b = new StringBuilder("{");
        b.append("\"clock\":").append(Json.q(START.plusMinutes(minute).toLocalTime().toString()));
        b.append(",\"strategy\":").append(Json.q(manager.getStrategy().getName()));
        b.append(",\"strategyKey\":").append(Json.q(strategyKey));
        b.append(",\"stations\":[");
        for (int i = 0; i < stations.size(); i++) {
            ChargingStation st = stations.get(i);
            b.append(i > 0 ? "," : "").append("{\"id\":").append(Json.q(st.getId()))
                    .append(",\"name\":").append(Json.q(st.getName())).append(",\"ports\":[");
            List<ChargingPort> ports = st.getPorts();
            for (int j = 0; j < ports.size(); j++) {
                ChargingPort p = ports.get(j);
                ChargingSession s = p.getCurrentSession();
                b.append(j > 0 ? "," : "").append("{\"id\":").append(Json.q(p.getId()))
                        .append(",\"powerKw\":").append(Json.num(p.getPowerKw()))
                        .append(",\"status\":").append(Json.q(String.valueOf(p.getStatus())))
                        .append(",\"busyMinutes\":").append(p.getBusyMinutes())
                        .append(",\"vehicleId\":").append(Json.q(s == null ? null : s.getVehicle().getId()))
                        .append(",\"plate\":").append(Json.q(s == null ? null : s.getVehicle().getLicensePlate()))
                        .append(",\"percent\":").append(s == null ? 0 : Math.round(s.getVehicle().getStateOfCharge()))
                        .append(",\"etaMinutes\":").append(s == null ? 0 : eta(p, s)).append("}");
            }
            b.append("]}");
        }
        b.append("],\"queue\":[");
        for (int i = 0; i < order.size(); i++) {
            ChargingRequest r = order.get(i);
            b.append(i > 0 ? "," : "").append("{\"position\":").append(i + 1)
                    .append(",\"vehicleId\":").append(Json.q(r.getVehicle().getId()))
                    .append(",\"plate\":").append(Json.q(r.getVehicle().getLicensePlate()))
                    .append(",\"priority\":").append(Json.q(String.valueOf(r.getPriorityLevel())))
                    .append(",\"arrival\":").append(r.getArrivalTime()).append("}");
        }
        b.append("],\"vehicles\":[");
        boolean first = true;
        for (String id : vehicles.keySet()) {
            b.append(first ? "" : ",").append(vehicleJson(id, order));
            first = false;
        }
        b.append("],\"log\":[");
        for (int i = 0; i < log.size(); i++) {
            b.append(i > 0 ? "," : "").append(Json.q(log.get(i)));
        }
        return b.append("]}").toString();
    }
}
