package com.blinkut.inventory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Issues HS256 JWTs. The gateway will verify them with the same secret. */
@Service
public class JwtService {
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final ObjectMapper JSON = new ObjectMapper();
    private final byte[] secret;

    public JwtService(@Value("${app.jwt-secret}") String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        if (this.secret.length < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 bytes");
        }
    }

    /** userId must be server-generated: it is not JSON-escaped. */
    public String issue(String userId) {
        long exp = Instant.now().plusSeconds(86_400).getEpochSecond();
        String body = encode("{\"alg\":\"HS256\",\"typ\":\"JWT\"}") + "."
                + encode("{\"sub\":\"" + userId + "\",\"exp\":" + exp + "}");
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return body + "." + B64.encodeToString(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Returns the user id, or throws 401. */
    public String verify(String authorization) {
        try {
            String[] p = authorization.substring("Bearer ".length()).split("\\.");
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            byte[] expected = mac.doFinal((p[0] + "." + p[1]).getBytes(StandardCharsets.UTF_8));
            if (authorization.startsWith("Bearer ") && p.length == 3
                    && MessageDigest.isEqual(expected, Base64.getUrlDecoder().decode(p[2]))) {
                JsonNode claims = JSON.readTree(Base64.getUrlDecoder().decode(p[1]));
                if (claims.path("exp").asLong() > Instant.now().getEpochSecond()) {
                    return claims.path("sub").asText();
                }
            }
        } catch (GeneralSecurityException | IOException | RuntimeException e) {
            // fall through to 401
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }

    private static String encode(String s) {
        return B64.encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }
}
