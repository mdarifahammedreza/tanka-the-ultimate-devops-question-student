package com.finlab.payment.validation;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.finlab.payment.domain.ErrorCode;
import com.finlab.payment.domain.PaymentException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RequestValidatorTest {

    @ParameterizedTest
    @ValueSource(strings = {"", "short", "has space 1234", "bad;char12345", "x'--12345678"})
    void rejectsBadIdempotencyKeys(String key) {
        assertThrows(PaymentException.class, () -> RequestValidator.idempotencyKey(key));
    }

    @Test
    void acceptsGoodIdempotencyKeyAndRejectsTooLong() {
        assertDoesNotThrow(() -> RequestValidator.idempotencyKey("abcd1234-_XYZ"));
        assertThrows(PaymentException.class, () -> RequestValidator.idempotencyKey("a".repeat(65)));
    }

    @Test
    void amountBounds() {
        assertThrows(PaymentException.class, () -> RequestValidator.amount(0));
        assertThrows(PaymentException.class, () -> RequestValidator.amount(-5));
        assertThrows(PaymentException.class, () -> RequestValidator.amount(100_000_001L));
        assertDoesNotThrow(() -> RequestValidator.amount(1));
        assertDoesNotThrow(() -> RequestValidator.amount(100_000_000L));
    }

    @Test
    void onlyUsdAndBdt() {
        assertDoesNotThrow(() -> RequestValidator.currency("USD"));
        assertDoesNotThrow(() -> RequestValidator.currency("BDT"));
        assertThrows(PaymentException.class, () -> RequestValidator.currency("EUR"));
        assertThrows(PaymentException.class, () -> RequestValidator.currency("usd"));
    }

    @Test
    void noteLimitsAndInjectionChars() {
        assertDoesNotThrow(() -> RequestValidator.note(""));
        assertDoesNotThrow(() -> RequestValidator.note("x".repeat(140)));
        assertThrows(PaymentException.class, () -> RequestValidator.note("x".repeat(141)));
        assertThrows(PaymentException.class, () -> RequestValidator.note("<script>alert(1)</script>"));
        assertThrows(PaymentException.class, () -> RequestValidator.note("line\nbreak"));
    }

    @Test
    void merchantNameRequired() {
        assertThrows(PaymentException.class, () -> RequestValidator.merchantName(""));
        assertThrows(PaymentException.class, () -> RequestValidator.merchantName("n".repeat(101)));
        assertDoesNotThrow(() -> RequestValidator.merchantName("Cafe Lab"));
    }

    @Test
    void webhookUrlRules() {
        assertDoesNotThrow(() -> RequestValidator.webhookUrl("http://merchant-sim:9000/hook"));
        assertDoesNotThrow(() -> RequestValidator.webhookUrl("https://example.com/h"));
        assertThrows(PaymentException.class, () -> RequestValidator.webhookUrl("ftp://example.com"));
        assertThrows(PaymentException.class, () -> RequestValidator.webhookUrl("javascript:alert(1)"));
        assertThrows(PaymentException.class, () -> RequestValidator.webhookUrl("http://user:pw@example.com"));
        assertThrows(PaymentException.class, () -> RequestValidator.webhookUrl("not a url"));
        assertThrows(PaymentException.class,
                () -> RequestValidator.webhookUrl("https://example.com/" + "a".repeat(2048)));
    }

    @Test
    void listLimit() {
        assertDoesNotThrow(() -> RequestValidator.listLimit(0));
        assertDoesNotThrow(() -> RequestValidator.listLimit(100));
        assertThrows(PaymentException.class, () -> RequestValidator.listLimit(101));
        assertThrows(PaymentException.class, () -> RequestValidator.listLimit(-1));
    }

    @Test
    void errorsAreInvalidArgumentAndDoNotEchoInput() {
        PaymentException e = assertThrows(PaymentException.class, () -> RequestValidator.id("user_id", "evil'\n"));
        assertEquals(ErrorCode.INVALID_ARGUMENT, e.code());
        assertEquals("user_id is missing or malformed", e.getMessage());
    }
}
