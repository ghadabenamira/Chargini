package com.team.evcharging.api;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Starts the web backend on http://localhost:8080 and serves the web page at "/". */
public class ApiServer {
    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        ChargingService service = new ChargingService();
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

        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            try (InputStream page = ApiServer.class.getResourceAsStream("/web/index.html")) {
                if (page == null || !("/".equals(path) || "/index.html".equals(path))) {
                    send(ex, 404, "Not found", "text/plain");
                    return;
                }
                send(ex, 200, new String(page.readAllBytes(), StandardCharsets.UTF_8), "text/html; charset=utf-8");
            }
        });

        server.start();
        System.out.println("EV charging server running: http://localhost:" + port);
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
