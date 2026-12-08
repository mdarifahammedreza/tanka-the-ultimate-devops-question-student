package com.finlab.payment.ops;

import com.finlab.payment.adapter.NatsClient;
import com.finlab.payment.config.AppConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** /healthz (liveness), /readyz (DB + NATS + downstreams), /metrics (Prometheus). */
@RestController
public class OpsController {
    private final JdbcTemplate jdbc;
    private final NatsClient nats;
    private final AppConfig config;
    private final PrometheusMeterRegistry registry;

    public OpsController(JdbcTemplate jdbc, NatsClient nats, AppConfig config, PrometheusMeterRegistry registry) {
        this.jdbc = jdbc;
        this.nats = nats;
        this.config = config;
        this.registry = registry;
    }

    @GetMapping("/healthz")
    public ResponseEntity<Map<String, Object>> healthz() {
        return ResponseEntity.ok(envelope(Map.of("status", "ok")));
    }

    @GetMapping("/readyz")
    public ResponseEntity<Map<String, Object>> readyz() {
        Map<String, Object> checks = new LinkedHashMap<>();
        checks.put("database", dbUp());
        checks.put("nats", nats.isConnected());
        checks.put("fraud_svc", reachable(config.fraudAddr()));
        checks.put("wallet_svc", reachable(config.walletAddr()));
        boolean ready = checks.values().stream().allMatch(Boolean.TRUE::equals);
        if (ready) {
            return ResponseEntity.ok(envelope(checks));
        }
        Map<String, Object> err = new LinkedHashMap<>();
        err.put("type", "internal");
        err.put("code", "not_ready");
        err.put("message", "dependencies not ready: " + checks);
        err.put("request_id", UUID.randomUUID().toString());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", err));
    }

    @GetMapping(value = "/metrics", produces = MediaType.TEXT_PLAIN_VALUE)
    public String metrics() {
        return registry.scrape();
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
