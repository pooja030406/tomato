package com.tomato.live.service;

import com.tomato.live.exception.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Verifies "t={unix_seconds},v1={hex}" where hex = HMAC-SHA256(secret, "{t}.{raw_body}"). */
@Component
public class WebhookSignature {
    private static final Pattern HEADER = Pattern.compile("t=(\\d{1,12}),v1=([0-9a-fA-F]{64})");

    private final String secret;
    private final long tolerance;
    private final Clock clock;

    public WebhookSignature(@Value("${app.webhook.secret}") String secret,
                            @Value("${app.webhook.tolerance-seconds}") long tolerance, Clock clock) {
        this.secret = secret;
        this.tolerance = tolerance;
        this.clock = clock;
    }

    public void verify(String header, byte[] body) {
        Matcher m = HEADER.matcher(header == null ? "" : header.trim());
        if (secret.isEmpty() || !m.matches()) throw invalid("Missing or malformed signature.");
        byte[] expected = sign(secret, m.group(1), body);
        if (!MessageDigest.isEqual(expected, HexFormat.of().parseHex(m.group(2)))) {
            throw invalid("Signature mismatch.");
        }
        if (Math.abs(clock.instant().getEpochSecond() - Long.parseLong(m.group(1))) > tolerance) {
            throw invalid("Signature timestamp is outside the tolerance window.");
        }
    }

    public static byte[] sign(String secret, String timestamp, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(body);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ApiException invalid(String message) {
        return ApiException.badRequest(message);
    }
}
