package com.finlab.payment.service;

import com.finlab.payment.domain.ErrorCode;
import com.finlab.payment.domain.Merchant;
import com.finlab.payment.domain.Payment;
import com.finlab.payment.domain.PaymentException;
import com.finlab.payment.store.MerchantStore;
import com.finlab.payment.store.PaymentStore;
import com.finlab.payment.validation.RequestValidator;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class PaymentQueries {
    private static final int DEFAULT_LIMIT = 20;

    private final PaymentStore payments;
    private final MerchantStore merchants;

    public PaymentQueries(PaymentStore payments, MerchantStore merchants) {
        this.payments = payments;
        this.merchants = merchants;
    }

    /** Visible to the payer or the merchant owner; anyone else gets NOT_FOUND. */
    public Payment get(String paymentId, String userId) {
        RequestValidator.id("payment_id", paymentId);
        RequestValidator.id("user_id", userId);
        Payment p = payments.findById(paymentId).orElseThrow(PaymentQueries::notFound);
        if (!p.userId().equals(userId) && !isMerchantOwner(p, userId)) {
            throw notFound();
        }
        return p;
    }

    public List<Payment> list(String userId, int limit) {
        RequestValidator.id("user_id", userId);
        RequestValidator.listLimit(limit);
        return payments.listByUser(userId, limit == 0 ? DEFAULT_LIMIT : limit);
    }

    private boolean isMerchantOwner(Payment p, String userId) {
        if (p.merchantId() == null) {
            return false;
        }
        return merchants.findById(p.merchantId()).map(Merchant::ownerUserId).filter(userId::equals).isPresent();
    }

    private static PaymentException notFound() {
        return new PaymentException(ErrorCode.NOT_FOUND, "payment not found");
    }
}
