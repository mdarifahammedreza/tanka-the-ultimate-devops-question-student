package com.finlab.payment.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AppConfigTest {
    private static Map<String, String> env() {
        Map<String, String> m = new HashMap<>();
        m.put("INTERNAL_TOKEN", "tok");
        m.put("DATABASE_URL", "postgres://u:p%40ss@pg:5433/paymentdb?sslmode=disable");
        m.put("NATS_URL", "nats://nats:4222");
        m.put("FRAUD_SVC_ADDR", "fraud-svc:50051");
        m.put("WALLET_SVC_ADDR", "wallet-svc:50051");
        return m;
    }

    @Test
    void convertsDatabaseUrl() {
        AppConfig c = AppConfig.fromEnv(env());
        assertEquals("jdbc:postgresql://pg:5433/paymentdb?sslmode=disable", c.jdbcUrl());
        assertEquals("u", c.dbUser());
        assertEquals("p@ss", c.dbPassword());
        assertEquals(50051, c.grpcPort());
    }

    @Test
    void failsFastListingMissingVars() {
        Map<String, String> e = env();
        e.remove("INTERNAL_TOKEN");
        e.remove("NATS_URL");
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> AppConfig.fromEnv(e));
        assertTrue(ex.getMessage().contains("INTERNAL_TOKEN") && ex.getMessage().contains("NATS_URL"));
    }

    @Test
    void toStringDoesNotLeakSecrets() {
        assertFalse(AppConfig.fromEnv(env()).toString().contains("tok"));
    }
}
