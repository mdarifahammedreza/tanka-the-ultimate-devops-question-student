package com.finlab.payment.config;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Immutable runtime configuration read once from environment variables; fails fast when incomplete. */
public record AppConfig(
        String internalToken,
        String jdbcUrl,
        String dbUser,
        String dbPassword,
        String natsUrl,
        String fraudAddr,
        String walletAddr,
        int grpcPort,
        int httpPort) {

    public static AppConfig fromEnv(Map<String, String> env) {
        List<String> missing = new ArrayList<>();
        String token = required(env, "INTERNAL_TOKEN", missing);
        String dbUrl = required(env, "DATABASE_URL", missing);
        String nats = required(env, "NATS_URL", missing);
        String fraud = required(env, "FRAUD_SVC_ADDR", missing);
        String wallet = required(env, "WALLET_SVC_ADDR", missing);
        if (!missing.isEmpty()) {
            throw new IllegalStateException("missing required environment variables: " + String.join(", ", missing));
        }
        String[] db = parseDatabaseUrl(dbUrl);
        return new AppConfig(token, db[0], db[1], db[2], nats, fraud, wallet, port(env, "GRPC_PORT", 50051),
                port(env, "HTTP_PORT", 8080));
    }

    /** Converts postgres://user:pass@host:port/db?params into {jdbcUrl, user, password}. */
    static String[] parseDatabaseUrl(String raw) {
        URI uri;
        try {
            uri = URI.create(raw);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("DATABASE_URL is not a valid URL");
        }
        String scheme = uri.getScheme();
        if (!"postgres".equals(scheme) && !"postgresql".equals(scheme)) {
            throw new IllegalStateException("DATABASE_URL must use the postgres:// scheme");
        }
        if (uri.getHost() == null || uri.getPath() == null || uri.getPath().length() < 2) {
            throw new IllegalStateException("DATABASE_URL must contain host and database name");
        }
        int dbPort = uri.getPort() == -1 ? 5432 : uri.getPort();
        String jdbc = "jdbc:postgresql://" + uri.getHost() + ":" + dbPort + uri.getPath()
                + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        String user = "";
        String pass = "";
        String info = uri.getRawUserInfo();
        if (info != null) {
            int idx = info.indexOf(':');
            user = decode(idx < 0 ? info : info.substring(0, idx));
            pass = idx < 0 ? "" : decode(info.substring(idx + 1));
        }
        return new String[] {jdbc, user, pass};
    }

    private static String decode(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }

    private static String required(Map<String, String> env, String key, List<String> missing) {
        String v = env.get(key);
        if (v == null || v.isBlank()) {
            missing.add(key);
            return "";
        }
        return v;
    }

    private static int port(Map<String, String> env, String key, int def) {
        String v = env.get(key);
        if (v == null || v.isBlank()) {
            return def;
        }
        try {
            int p = Integer.parseInt(v.trim());
            if (p < 1 || p > 65535) {
                throw new NumberFormatException();
            }
            return p;
        } catch (NumberFormatException e) {
            throw new IllegalStateException(key + " must be a valid port");
        }
    }

    @Override
    public String toString() {
        return "AppConfig[grpcPort=" + grpcPort + ", natsUrl=" + natsUrl + ", fraudAddr=" + fraudAddr
                + ", walletAddr=" + walletAddr + "]";
    }
}
