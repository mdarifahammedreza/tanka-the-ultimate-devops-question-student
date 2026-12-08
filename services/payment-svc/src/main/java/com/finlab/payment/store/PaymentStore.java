package com.finlab.payment.store;

import com.finlab.payment.domain.Payment;
import com.finlab.payment.domain.PaymentStatus;
import java.util.List;
import java.util.Optional;

public interface PaymentStore {
    /** @return false when (user_id, idempotency_key) already exists. */
    boolean insert(Payment payment);

    Optional<Payment> findById(String id);

    Optional<Payment> findByIdempotencyKey(String userId, String idempotencyKey);

    /** Compare-and-set persist of the mutable fields; false if the stored status is not {@code expected}. */
    boolean update(Payment payment, PaymentStatus expected);

    List<Payment> listByUser(String userId, int limit);
}
