package com.finlab.payment.grpc;

import com.finlab.payment.config.AppConfig;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.protobuf.services.HealthStatusManager;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** Starts the gRPC server last and stops it first, draining in-flight calls before dependencies close. */
@Component
public class GrpcServerLifecycle implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(GrpcServerLifecycle.class);
    private static final int DRAIN_SECONDS = 25;

    private final AppConfig config;
    private final PaymentGrpcService service;
    private final MeterRegistry metrics;
    private final HealthStatusManager health = new HealthStatusManager();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private Server server;

    public GrpcServerLifecycle(AppConfig config, PaymentGrpcService service, MeterRegistry metrics) {
        this.config = config;
        this.service = service;
        this.metrics = metrics;
    }

    @Override
    public void start() {
        try {
            // interceptors added last run first: request context wraps auth so rejections are measured
            server = ServerBuilder.forPort(config.grpcPort())
                    .executor(executor)
                    .addService(service)
                    .addService(health.getHealthService())
                    .intercept(new InternalAuthInterceptor(config.internalToken()))
                    .intercept(new RequestContextInterceptor(metrics))
                    .build()
                    .start();
        } catch (IOException e) {
            throw new IllegalStateException("cannot start gRPC server", e);
        }
        health.setStatus("", io.grpc.health.v1.HealthCheckResponse.ServingStatus.SERVING);
        log.info("grpc server started port={}", config.grpcPort());
    }

    @Override
    public void stop() {
        if (server == null) {
            return;
        }
        health.enterTerminalState();
        server.shutdown();
        try {
            if (!server.awaitTermination(DRAIN_SECONDS, TimeUnit.SECONDS)) {
                server.shutdownNow();
            }
        } catch (InterruptedException e) {
            server.shutdownNow();
            Thread.currentThread().interrupt();
        }
        executor.shutdown();
        server = null;
        log.info("grpc server stopped");
    }

    @Override
    public boolean isRunning() {
        return server != null && !server.isShutdown();
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }
}
