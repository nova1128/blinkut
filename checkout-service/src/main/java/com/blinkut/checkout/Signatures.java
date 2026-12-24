package com.blinkut.checkout;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")> */
@Component
public class Signatures {
    private static final Pattern HEADER = Pattern.compile("t=(\\d{1,12}),v1=([0-9a-fA-F]{64})");
    private final byte[] secret;

    public Signatures(@Value("${app.webhook-secret}") String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String sign(long timestamp, byte[] body) {
        return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(hmac(timestamp, body));
    }

    public boolean verify(String header, byte[] body) {
        var m = HEADER.matcher(header == null ? "" : header);
        if (!m.matches()) return false;
        long t = Long.parseLong(m.group(1));
        if (Math.abs(Instant.now().getEpochSecond() - t) > 300) return false;
        return MessageDigest.isEqual(hmac(t, body), HexFormat.of().parseHex(m.group(2)));
    }

    private byte[] hmac(long timestamp, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(body);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
