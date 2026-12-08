package com.finlab.payment.grpc;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import java.util.concurrent.TimeUnit;
import org.slf4j.MDC;

/** Adds the internal token and current request id to outgoing calls and enforces a default deadline. */
public class OutboundHeadersInterceptor implements ClientInterceptor {
    private static final long DEADLINE_SECONDS = 3;

    private final String token;

    public OutboundHeadersInterceptor(String token) {
        this.token = token;
    }

    @Override
    public <Q, R> ClientCall<Q, R> interceptCall(MethodDescriptor<Q, R> method, CallOptions options, Channel next) {
        CallOptions withDeadline = options.getDeadline() == null
                ? options.withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS) : options;
        String requestId = MDC.get(RequestContextInterceptor.MDC_KEY);
        return new ForwardingClientCall.SimpleForwardingClientCall<>(next.newCall(method, withDeadline)) {
            @Override
            public void start(Listener<R> listener, Metadata headers) {
                headers.put(InternalAuthInterceptor.TOKEN, token);
                if (requestId != null) {
                    headers.put(RequestContextInterceptor.REQUEST_ID, requestId);
                }
                super.start(listener, headers);
            }
        };
    }
}
