package com.repopulse.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Verifies GitHub X-Hub-Signature-256 HMAC-SHA256 webhook signatures in constant time.
 */
@Component
public class WebhookSignatureVerifier {

    private static final Logger logger =
            LoggerFactory.getLogger(WebhookSignatureVerifier.class);

    private static final String SIGNATURE_PREFIX = "sha256=";
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final String webhookSecret;

    public WebhookSignatureVerifier(
            @Value("${github.webhook.secret:}") String webhookSecret) {
        this.webhookSecret = webhookSecret;
    }

    public boolean isValid(byte[] payload, String signatureHeader) {
        if (webhookSecret == null || webhookSecret.isBlank()) {
            logger.debug("GitHub webhook secret is not configured; skipping signature check");
            return true;
        }
        if (payload == null || signatureHeader == null || !signatureHeader.startsWith(SIGNATURE_PREFIX)) {
            return false;
        }

        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(
                    webhookSecret.getBytes(StandardCharsets.UTF_8),
                    HMAC_ALGORITHM
            ));
            byte[] expectedDigest = mac.doFinal(payload);
            String expectedSignature = SIGNATURE_PREFIX + HexFormat.of().formatHex(expectedDigest);

            return MessageDigest.isEqual(
                    expectedSignature.getBytes(StandardCharsets.UTF_8),
                    signatureHeader.getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception ex) {
            logger.error("Failed to verify GitHub webhook signature", ex);
            return false;
        }
    }
}
