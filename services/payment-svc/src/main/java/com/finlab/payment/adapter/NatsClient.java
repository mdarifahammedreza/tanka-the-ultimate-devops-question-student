package com.finlab.payment.adapter;

import io.nats.client.Connection;
import io.nats.client.JetStream;
import io.nats.client.JetStreamApiException;
import io.nats.client.JetStreamManagement;
import io.nats.client.Nats;
import io.nats.client.Options;
import io.nats.client.api.StorageType;
import io.nats.client.api.StreamConfiguration;
import java.io.IOException;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Owns the NATS connection and the idempotent creation of the PAYMENTS stream. */
public class NatsClient implements AutoCloseable {
    public static final String STREAM = "PAYMENTS";
    private static final Logger log = LoggerFactory.getLogger(NatsClient.class);
    private static final int CONNECT_ATTEMPTS = 30;

    private final Connection connection;
    private final JetStream jetStream;

    private NatsClient(Connection connection) throws IOException {
        this.connection = connection;
        this.jetStream = connection.jetStream();
    }

    public static NatsClient connect(String url) throws IOException, JetStreamApiException, InterruptedException {
        Options opts = new Options.Builder().server(url).maxReconnects(-1).reconnectWait(Duration.ofSeconds(1))
                .connectionTimeout(Duration.ofSeconds(3)).build();
        NatsClient client = new NatsClient(connectWithRetry(opts));
        client.ensureStream();
        return client;
    }

    private static Connection connectWithRetry(Options opts) throws InterruptedException, IOException {
        IOException last = null;
        for (int i = 1; i <= CONNECT_ATTEMPTS; i++) {
            try {
                return Nats.connect(opts);
            } catch (IOException e) {
                last = e;
                log.warn("nats not reachable yet attempt={}/{}", i, CONNECT_ATTEMPTS);
                Thread.sleep(2000);
            }
        }
        throw last;
    }

    private void ensureStream() throws IOException, JetStreamApiException {
        JetStreamManagement jsm = connection.jetStreamManagement();
        try {
            jsm.getStreamInfo(STREAM);
            log.info("stream exists name={}", STREAM);
        } catch (JetStreamApiException e) {
            if (e.getApiErrorCode() != 10059 && e.getErrorCode() != 404) {
                throw e;
            }
            jsm.addStream(StreamConfiguration.builder().name(STREAM).subjects("payments.>")
                    .storageType(StorageType.File).build());
            log.info("stream created name={}", STREAM);
        }
    }

    public JetStream jetStream() {
        return jetStream;
    }

    public boolean isConnected() {
        return connection.getStatus() == Connection.Status.CONNECTED;
    }

    @Override
    public void close() {
        try {
            connection.drain(Duration.ofSeconds(10));
        } catch (Exception e) {
            log.warn("nats drain failed", e);
        }
    }
}
