package com.finlab.payment.service;

import com.finlab.payment.domain.ErrorCode;
import com.finlab.payment.domain.Merchant;
import com.finlab.payment.domain.PaymentException;
import com.finlab.payment.port.LedgerClient;
import com.finlab.payment.port.LedgerException;
import com.finlab.payment.store.MerchantStore;
import com.finlab.payment.validation.RequestValidator;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class MerchantService {
    private static final Logger log = LoggerFactory.getLogger(MerchantService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final MerchantStore merchants;
    private final LedgerClient ledger;

    public MerchantService(MerchantStore merchants, LedgerClient ledger) {
        this.merchants = merchants;
        this.ledger = ledger;
    }

    public Merchant create(String ownerUserId, String name, String webhookUrl, String currency) {
        RequestValidator.id("owner_user_id", ownerUserId);
        RequestValidator.merchantName(name);
        RequestValidator.webhookUrl(webhookUrl);
        RequestValidator.currency(currency);
        String walletId = createWallet(ownerUserId, currency);
        Merchant m = new Merchant(UUID.randomUUID().toString(), ownerUserId, name, walletId, webhookUrl,
                newSecret(), currency, Instant.now().truncatedTo(ChronoUnit.MICROS));
        merchants.insert(m);
        return m;
    }

    public Merchant get(String merchantId) {
        RequestValidator.id("merchant_id", merchantId);
        return merchants.findById(merchantId)
                .orElseThrow(() -> new PaymentException(ErrorCode.NOT_FOUND, "merchant not found"));
    }

    private String createWallet(String ownerUserId, String currency) {
        try {
            return ledger.createWallet(ownerUserId, currency);
        } catch (LedgerException e) {
            log.error("merchant wallet creation failed", e);
            throw new PaymentException(ErrorCode.INTERNAL, "wallet_error");
        }
    }

    private static String newSecret() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }
}
