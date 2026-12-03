package com.team.evcharging.api;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.team.evcharging.ai.ChatApi;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Starts the web backend on http://localhost:8080. "/" serves the driver page (driver.html); other pages in resources/web are served by name. */
public class ApiServer {
    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        ChargingService service = new ChargingService();
        Accounts accounts = new Accounts();
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);

        server.createContext("/api/", ex -> {
            try {
                ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
                ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
                if ("OPTIONS".equals(ex.getRequestMethod())) {
                    send(ex, 204, "", "text/plain");
                    return;
                }
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> in = Json.parseFlat(body);
                String out;
                switch (ex.getRequestURI().getPath()) {
                    case "/api/state" -> out = service.stateJson();
                    case "/api/requests" -> out = service.submit(in);
                    case "/api/advance" -> out = service.advance(
                            (int) Double.parseDouble(in.getOrDefault("minutes", "0")));
                    case "/api/strategy" -> out = service.setStrategy(in.get("strategy"));
                    case "/api/cancel" -> out = service.cancel(in.get("vehicleId"));
                    case "/api/demo" -> out = service.demo();
                    case "/api/reset" -> out = service.reset();
                    case "/api/register" -> {
                        String token = accounts.register(in);
                        setCookie(ex, token);
                        out = accounts.meJson(token);
                    }
                    case "/api/login" -> {
                        String token = accounts.login(in.get("email"), in.get("password"));
                        setCookie(ex, token);
                        out = accounts.meJson(token);
                    }
                    case "/api/logout" -> {
                        accounts.logout(cookie(ex));
                        ex.getResponseHeaders().add("Set-Cookie", "session=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0");
                        out = "{\"ok\":true}";
                    }
                    case "/api/me" -> {
                        String me = accounts.meJson(cookie(ex));
                        if (me == null) {
                            send(ex, 401, Json.error("Not signed in"), "application/json");
                            return;
                        }
                        out = me;
                    }
                    default -> {
                        send(ex, 404, Json.error("Unknown endpoint"), "application/json");
                        return;
                    }
                }
                send(ex, 200, out, "application/json");
            } catch (IllegalArgumentException | IllegalStateException e) {
                send(ex, 400, Json.error(e.getMessage()), "application/json");
            } catch (Exception e) {
                send(ex, 500, Json.error("Server error"), "application/json");
            }
        });

        // AI Charging Assistant (optional): the rest of the application works without it.
        try {
            new ChatApi(service).register(server);
        } catch (RuntimeException e) {
            System.err.println("AI assistant disabled: " + e.getMessage());
        }

        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            String name = "/".equals(path) ? "driver.html" : path.substring(1);
            if (!name.matches("[A-Za-z0-9_-]+\\.(html|css|js|svg)")) {
                send(ex, 404, "Not found", "text/plain");
                return;
            }
            try (InputStream page = ApiServer.class.getResourceAsStream("/web/" + name)) {
                if (page == null) {
                    send(ex, 404, "Not found", "text/plain");
                    return;
                }
                send(ex, 200, new String(page.readAllBytes(), StandardCharsets.UTF_8), contentType(name));
            }
        });

        server.start();
        System.out.println("EV charging server running: http://localhost:" + port);
    }

    private static String cookie(HttpExchange ex) {
        String header = ex.getRequestHeaders().getFirst("Cookie");
        if (header == null) {
            return null;
        }
        for (String part : header.split(";")) {
            String c = part.trim();
            if (c.startsWith("session=")) {
                return c.substring("session=".length());
            }
        }
        return null;
    }

    private static void setCookie(HttpExchange ex, String token) {
        ex.getResponseHeaders().add("Set-Cookie", "session=" + token + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=86400");
    }

    private static String contentType(String name) {
        if (name.endsWith(".css")) {
            return "text/css; charset=utf-8";
        }
        if (name.endsWith(".js")) {
            return "text/javascript; charset=utf-8";
        }
        if (name.endsWith(".svg")) {
            return "image/svg+xml";
        }
        return "text/html; charset=utf-8";
    }

    private static void send(HttpExchange ex, int code, String body, String type) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(code, code == 204 ? -1 : bytes.length);
        if (code != 204) {
            try (OutputStream o = ex.getResponseBody()) {
                o.write(bytes);
            }
        } else {
            ex.close();
        }
    }
}
