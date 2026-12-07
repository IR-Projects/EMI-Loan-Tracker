package com.emitracker.domain.payment.webhook;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/**
 * Proves a webhook really came from the provider, using a secret only both sides know
 * (HMAC-SHA256). Without this, anyone who learns the URL could post a fake "payment received".
 *
 * <p>Signatures are compared in constant time ({@link MessageDigest#isEqual}) so response
 * timing does not leak how many characters of a forged signature were right.
 */
public final class WebhookSignatureVerifier {

    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] secret;

    public WebhookSignatureVerifier(byte[] secret) {
        Objects.requireNonNull(secret, "secret must not be null");
        if (secret.length == 0) {
            throw new IllegalArgumentException("secret must not be empty");
        }
        this.secret = secret.clone();
    }

    /** The signature the provider should have attached to these fields. */
    public String sign(String eventId, UUID loanId, long amountMinor, String currency, long timestampEpochSeconds) {
        String canonical = String.join("|",
                eventId, loanId.toString(), Long.toString(amountMinor), currency,
                Long.toString(timestampEpochSeconds));
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }

    public boolean verify(WebhookPayload payload) {
        if (payload == null || payload.signature() == null || payload.eventId() == null
                || payload.loanId() == null || payload.currency() == null) {
            return false;
        }
        String expected = sign(payload.eventId(), payload.loanId(), payload.amountMinor(),
                payload.currency(), payload.timestampEpochSeconds());
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                payload.signature().getBytes(StandardCharsets.UTF_8));
    }
}
