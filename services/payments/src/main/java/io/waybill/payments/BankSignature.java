package io.waybill.payments;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/** Proves that a request comes from the bank: HMAC-SHA256 over {@code timestamp.body}. */
@Component
class BankSignature {

    static final String SIGNATURE = "X-Bank-Signature";
    static final String TIMESTAMP = "X-Bank-Timestamp";

    private static final Duration TOLERANCE = Duration.ofMinutes(5);

    private final SecretKeySpec key;

    BankSignature(BankProperties bank) {
        this.key = new SecretKeySpec(bank.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    static class BadSignatureException extends RuntimeException {

        BadSignatureException() {
            super("The signature is missing, wrong or too old");
        }
    }

    void check(String signature, long timestamp, byte[] body) {
        var age = Duration.between(Instant.ofEpochSecond(timestamp), Instant.now()).abs();
        // isEqual takes the same time wherever the first difference is
        if (age.compareTo(TOLERANCE) > 0
                || !MessageDigest.isEqual(
                        sign(timestamp, body).getBytes(StandardCharsets.UTF_8),
                        signature.getBytes(StandardCharsets.UTF_8))) {
            throw new BadSignatureException();
        }
    }

    String sign(long timestamp, byte[] body) {
        try {
            var mac = Mac.getInstance(key.getAlgorithm());
            mac.init(key);
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
