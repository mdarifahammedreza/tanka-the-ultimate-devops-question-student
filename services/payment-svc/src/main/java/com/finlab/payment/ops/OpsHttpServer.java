package com.finlab.payment.ops;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finlab.payment.adapter.NatsClient;
import com.finlab.payment.config.AppConfig;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * /healthz (liveness), /readyz (DB + NATS + downstreams), /metrics (Prometheus).
 * The public API is gRPC, so the JDK's HttpServer replaces Tomcat + Spring MVC here: three GET
 * endpoints don't justify a full servlet stack and its CVE surface.
 */
@Component
public class OpsHttpServer implements SmartLifecycle {
    private static final String JSON = "application/json";

    private final JdbcTemplate jdbc;
    private final NatsClient nats;
    private final AppConfig config;
    private final PrometheusMeterRegistry registry;
    private final ObjectMapper mapper;
    private HttpServer server;

    public OpsHttpServer(JdbcTemplate jdbc, NatsClient nats, AppConfig config,
                         PrometheusMeterRegistry registry, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.nats = nats;
        this.config = config;
        this.registry = registry;
        this.mapper = mapper;
    }

    @Override
    public void start() {
        try {
            server = HttpServer.create(new InetSocketAddress(config.httpPort()), 0);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot bind ops port " + config.httpPort(), e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/healthz", ex -> respond(ex, 200, JSON, json(envelope(Map.of("status", "ok")))));
        server.createContext("/readyz", this::readyz);
        server.createContext("/metrics", ex -> respond(ex, 200, "text/plain; version=0.0.4", registry.scrape()));
        server.start();
    }

    @Override
    public void stop() {
        if (server != null) {
            server.stop(1);
        }
    }

    @Override
    public boolean isRunning() {
        return server != null;
    }

    private void readyz(HttpExchange ex) throws IOException {
        Map<String, Object> checks = new LinkedHashMap<>();
        checks.put("database", dbUp());
        checks.put("nats", nats.isConnected());
        checks.put("fraud_svc", reachable(config.fraudAddr()));
        checks.put("wallet_svc", reachable(config.walletAddr()));
        if (checks.values().stream().allMatch(Boolean.TRUE::equals)) {
            respond(ex, 200, JSON, json(envelope(checks)));
            return;
        }
        Map<String, Object> err = new LinkedHashMap<>();
        err.put("type", "internal");
        err.put("code", "not_ready");
        err.put("message", "dependencies not ready: " + checks);
        err.put("request_id", UUID.randomUUID().toString());
        respond(ex, 503, JSON, json(Map.of("error", err)));
    }

    private static void respond(HttpExchange ex, int status, String type, String body) throws IOException {
        if (!"GET".equals(ex.getRequestMethod())) {
            status = 405;
            body = "";
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    private String json(Object value) throws IOException {
        return mapper.writeValueAsString(value);
    }

    private boolean dbUp() {
        try {
            return Integer.valueOf(1).equals(jdbc.queryForObject("SELECT 1", Integer.class));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean reachable(String addr) {
        int idx = addr.lastIndexOf(':');
        if (idx < 1) {
            return false;
        }
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(addr.substring(0, idx), Integer.parseInt(addr.substring(idx + 1))), 1000);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static Map<String, Object> envelope(Object data) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("data", data);
        m.put("request_id", UUID.randomUUID().toString());
        return m;
    }
}
