package com.finlab.payment.port;

import com.finlab.payment.domain.Payment;

public interface RiskScorer {
    /** @throws RuntimeException when the scoring service is unreachable or answers nonsense. */
    RiskAssessment score(Payment payment, String counterpartyId);
}
