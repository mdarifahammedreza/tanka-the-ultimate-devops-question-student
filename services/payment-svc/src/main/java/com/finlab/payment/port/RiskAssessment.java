package com.finlab.payment.port;

import com.finlab.payment.domain.RiskDecision;

public record RiskAssessment(int score, RiskDecision decision) {}
