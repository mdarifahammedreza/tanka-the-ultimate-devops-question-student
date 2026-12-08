package com.finlab.payment.grpc;

import io.grpc.ForwardingServerCall;
import io.grpc.ForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.MDC;

/** Puts x-request-id into the MDC for every callback and records request count and latency. */
public class RequestContextInterceptor implements ServerInterceptor {
    public static final String MDC_KEY = "request_id";
    public static final Metadata.Key<String> REQUEST_ID =
            Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER);

    private final MeterRegistry metrics;

    public RequestContextInterceptor(MeterRegistry metrics) {
        this.metrics = metrics;
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
                                                       ServerCallHandler<Q, R> next) {
        String requestId = sanitize(headers.get(REQUEST_ID));
        String method = call.getMethodDescriptor().getFullMethodName();
        long start = System.nanoTime();
        ServerCall<Q, R> measured = new ForwardingServerCall.SimpleForwardingServerCall<>(call) {
            @Override
            public void close(Status status, Metadata trailers) {
                record(method, status, System.nanoTime() - start);
                super.close(status, trailers);
            }
        };
        try (MDC.MDCCloseable ignored = MDC.putCloseable(MDC_KEY, requestId)) {
            return new ContextListener<>(next.startCall(measured, headers), requestId);
        }
    }

    private void record(String method, Status status, long nanos) {
        String code = status.getCode().name();
        metrics.counter("payment_svc_grpc_requests", "method", method, "code", code).increment();
        Timer.builder("payment_svc_grpc_request_duration").tags("method", method, "code", code)
                .publishPercentileHistogram().register(metrics).record(nanos, TimeUnit.NANOSECONDS);
    }

    /** Accepts only short, safe ids so a caller cannot inject into log lines. */
    private static String sanitize(String id) {
        if (id != null && id.matches("^[A-Za-z0-9._-]{1,64}$")) {
            return id;
        }
        return UUID.randomUUID().toString();
    }

    private static final class ContextListener<Q> extends ForwardingServerCallListener.SimpleForwardingServerCallListener<Q> {
        private final String requestId;

        ContextListener(ServerCall.Listener<Q> delegate, String requestId) {
            super(delegate);
            this.requestId = requestId;
        }

        @Override
        public void onMessage(Q message) {
            with(() -> super.onMessage(message));
        }

        @Override
        public void onHalfClose() {
            with(super::onHalfClose);
        }

        @Override
        public void onCancel() {
            with(super::onCancel);
        }

        @Override
        public void onComplete() {
            with(super::onComplete);
        }

        private void with(Runnable r) {
            try (MDC.MDCCloseable ignored = MDC.putCloseable(MDC_KEY, requestId)) {
                r.run();
            }
        }
    }
}
