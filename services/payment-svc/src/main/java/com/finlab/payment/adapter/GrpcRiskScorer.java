package com.finlab.payment.adapter;

import com.finlab.payment.domain.Payment;
import com.finlab.payment.domain.RiskDecision;
import com.finlab.payment.port.RiskAssessment;
import com.finlab.payment.port.RiskScorer;
import com.finlab.proto.fraud.v1.Decision;
import com.finlab.proto.fraud.v1.FraudServiceGrpc;
import com.finlab.proto.fraud.v1.ScoreRequest;
import com.finlab.proto.fraud.v1.ScoreResponse;
import io.grpc.Channel;

public class GrpcRiskScorer implements RiskScorer {
    private final FraudServiceGrpc.FraudServiceBlockingStub stub;

    public GrpcRiskScorer(Channel fraudChannel) {
        this.stub = FraudServiceGrpc.newBlockingStub(fraudChannel);
    }

    @Override
    public RiskAssessment score(Payment p, String counterpartyId) {
        ScoreResponse r = stub.score(ScoreRequest.newBuilder()
                .setPaymentId(p.id())
                .setUserId(p.userId())
                .setAmountMinor(p.amountMinor())
                .setCurrency(p.currency())
                .setPaymentType(p.type().name())
                .setCounterpartyId(counterpartyId)
                .build());
        return new RiskAssessment(r.getScore(), toDecision(r.getDecision()));
    }

    private static RiskDecision toDecision(Decision d) {
        return switch (d) {
            case DECISION_ALLOW -> RiskDecision.ALLOW;
            case DECISION_REVIEW -> RiskDecision.REVIEW;
            case DECISION_BLOCK -> RiskDecision.BLOCK;
            default -> throw new IllegalStateException("fraud-svc returned an unspecified decision");
        };
    }
}
