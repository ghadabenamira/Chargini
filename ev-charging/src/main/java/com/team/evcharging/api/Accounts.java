package com.team.evcharging.api;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Demo-level accounts kept in memory: salted PBKDF2 password hashes and random session tokens. */
final class Accounts {
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern PHONE = Pattern.compile("^\\+?[0-9]{8,15}$");

    private record User(String first, String last, String email, String phone, String brand,
                        String model, String plate, double battery, double maxKw,
                        byte[] salt, byte[] hash) { }

    private final Map<String, User> users = new HashMap<>();
    private final Map<String, String> sessions = new HashMap<>();
    private final SecureRandom random = new SecureRandom();

    /** Creates an account and returns a session token. */
    synchronized String register(Map<String, String> p) {
        String first = field(p, "firstName", "First name", 60);
        String last = field(p, "lastName", "Last name", 60);
        String email = field(p, "email", "Email", 120).toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(email).matches()) {
            throw new IllegalArgumentException("Enter a valid email address.");
        }
        String phone = field(p, "phone", "Phone number", 30).replaceAll("[\\s().-]", "");
        if (!PHONE.matcher(phone).matches()) {
            throw new IllegalArgumentException("Enter a valid phone number (8 to 15 digits, optional +).");
        }
        String password = p.get("password");
        if (password == null || password.length() < 8 || password.length() > 72) {
            throw new IllegalArgumentException("Password must be 8 to 72 characters.");
        }
        String brand = field(p, "brand", "Brand", 40);
        String model = field(p, "model", "Model", 40);
        String plate = field(p, "plate", "Licence plate", 20);
        if (plate.length() < 3) {
            throw new IllegalArgumentException("Enter a valid licence plate.");
        }
        double battery = optional(p, "battery", "Battery capacity");
        double maxKw = optional(p, "maxKw", "Max charging power");
        if (users.containsKey(email)) {
            throw new IllegalArgumentException("An account with this email already exists.");
        }
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        users.put(email, new User(first, last, email, phone, brand, model, plate,
                battery, maxKw, salt, hash(password, salt)));
        return newSession(email);
    }

    /** Checks the password and returns a session token. */
    synchronized String login(String email, String password) {
        User u = users.get(email == null ? "" : email.trim().toLowerCase(Locale.ROOT));
        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Incorrect email or password.");
        }
        byte[] h = hash(password, u != null ? u.salt() : new byte[16]);
        if (u == null || !MessageDigest.isEqual(h, u.hash())) {
            throw new IllegalArgumentException("Incorrect email or password.");
        }
        return newSession(u.email());
    }

    synchronized void logout(String token) {
        if (token != null) {
            sessions.remove(token);
        }
    }

    /** Profile of the signed-in user as JSON, or null if the token is not valid. Never includes the password. */
    synchronized String meJson(String token) {
        String email = token == null ? null : sessions.get(token);
        User u = email == null ? null : users.get(email);
        if (u == null) {
            return null;
        }
        return "{\"firstName\":" + Json.q(u.first()) + ",\"lastName\":" + Json.q(u.last())
                + ",\"email\":" + Json.q(u.email()) + ",\"phone\":" + Json.q(u.phone())
                + ",\"brand\":" + Json.q(u.brand()) + ",\"model\":" + Json.q(u.model())
                + ",\"plate\":" + Json.q(u.plate())
                + ",\"batteryKwh\":" + (u.battery() > 0 ? Json.num(u.battery()) : "null")
                + ",\"maxKw\":" + (u.maxKw() > 0 ? Json.num(u.maxKw()) : "null") + "}";
    }

    private String newSession(String email) {
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        sessions.put(token, email);
        return token;
    }

    private static byte[] hash(String password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 120_000, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Password hashing is not available", e);
        }
    }

    private static String field(Map<String, String> p, String key, String label, int max) {
        String v = p.get(key);
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException(label + " is required.");
        }
        v = v.trim();
        if (v.length() > max) {
            throw new IllegalArgumentException(label + " is too long.");
        }
        return v;
    }

    private static double optional(Map<String, String> p, String key, String label) {
        String v = p.get(key);
        if (v == null || v.isBlank()) {
            return 0;
        }
        try {
            double d = Double.parseDouble(v.trim());
            if (d <= 0 || d > 1000) {
                throw new IllegalArgumentException(label + " must be between 0 and 1000.");
            }
            return d;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " must be a number.");
        }
    }
}
