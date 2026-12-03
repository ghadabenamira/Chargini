package com.team.evcharging.api;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

class AccountsTest {
    private static Map<String, String> form(String email) {
        return Json.parseFlat("{\"firstName\":\"Amira\",\"lastName\":\"Ben\",\"email\":\"" + email
                + "\",\"phone\":\"+216 20 123 456\",\"password\":\"correct horse\",\"brand\":\"Renault\","
                + "\"model\":\"Zoe\",\"plate\":\"123 TUN 4567\",\"battery\":\"52\",\"maxKw\":\"50\"}");
    }

    @Test
    void registerSignsInAndNeverReturnsThePassword() {
        Accounts a = new Accounts();
        String token = a.register(form("a@b.tn"));
        String me = a.meJson(token);
        assertTrue(me.contains("\"email\":\"a@b.tn\""));
        assertTrue(me.contains("\"phone\":\"+21620123456\""));
        assertTrue(me.contains("\"plate\":\"123 TUN 4567\""));
        assertFalse(me.toLowerCase().contains("password"));
        assertFalse(me.contains("correct horse"));
    }

    @Test
    void duplicateEmailIsRejectedIgnoringCase() {
        Accounts a = new Accounts();
        a.register(form("a@b.tn"));
        assertThrows(IllegalArgumentException.class, () -> a.register(form("A@B.TN")));
    }

    @Test
    void loginAcceptsTheRightPasswordOnly() {
        Accounts a = new Accounts();
        a.register(form("a@b.tn"));
        assertNotNull(a.meJson(a.login("A@b.tn", "correct horse")));
        assertThrows(IllegalArgumentException.class, () -> a.login("a@b.tn", "wrong password"));
        assertThrows(IllegalArgumentException.class, () -> a.login("nobody@b.tn", "correct horse"));
        assertThrows(IllegalArgumentException.class, () -> a.login("a@b.tn", ""));
    }

    @Test
    void invalidInputIsRejected() {
        Accounts a = new Accounts();
        Map<String, String> badEmail = form("not-an-email");
        assertThrows(IllegalArgumentException.class, () -> a.register(badEmail));
        Map<String, String> badPhone = form("x@y.tn");
        badPhone.put("phone", "123");
        assertThrows(IllegalArgumentException.class, () -> a.register(badPhone));
        Map<String, String> shortPassword = form("z@y.tn");
        shortPassword.put("password", "short");
        assertThrows(IllegalArgumentException.class, () -> a.register(shortPassword));
    }

    @Test
    void logoutEndsTheSession() {
        Accounts a = new Accounts();
        String token = a.register(form("a@b.tn"));
        a.logout(token);
        assertNull(a.meJson(token));
        assertNull(a.meJson(null));
    }
}
