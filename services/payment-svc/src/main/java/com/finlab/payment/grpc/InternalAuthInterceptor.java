package com.finlab.payment.grpc;

import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Rejects every call lacking the shared internal token; only the standard health service is exempt. */
public class InternalAuthInterceptor implements ServerInterceptor {
    public static final Metadata.Key<String> TOKEN =
            Metadata.Key.of("x-internal-token", Metadata.ASCII_STRING_MARSHALLER);
    private static final String HEALTH_PREFIX = "grpc.health.v1.Health/";

    private final byte[] expected;

    public InternalAuthInterceptor(String token) {
        this.expected = token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
                                                       ServerCallHandler<Q, R> next) {
        if (call.getMethodDescriptor().getFullMethodName().startsWith(HEALTH_PREFIX) || authorized(headers)) {
            return next.startCall(call, headers);
        }
        call.close(Status.UNAUTHENTICATED.withDescription("invalid internal token"), new Metadata());
        return new ServerCall.Listener<>() {};
    }

    private boolean authorized(Metadata headers) {
        String got = headers.get(TOKEN);
        return got != null && MessageDigest.isEqual(expected, got.getBytes(StandardCharsets.UTF_8));
    }
}
