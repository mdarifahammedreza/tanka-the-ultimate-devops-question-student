package com.finlab.payment.port;

import com.finlab.payment.domain.Payment;

/** Implementations must not throw: a failed publish must never undo a committed payment. */
public interface EventPublisher {
    void publishCompleted(Payment payment);

    void publishRefunded(Payment payment);
}
