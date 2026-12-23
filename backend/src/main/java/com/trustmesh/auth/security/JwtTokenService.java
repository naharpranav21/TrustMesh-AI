package com.trustmesh.auth.security;

import com.trustmesh.auth.entity.Role;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class JwtTokenService {

    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder URL_DECODER = Base64.getUrlDecoder();

    private final ObjectMapper objectMapper;
    private final byte[] secretBytes;
    private final long expirationSeconds;

    public JwtTokenService(
            ObjectMapper objectMapper,
            @Value("${trustmesh.jwt.secret:trustmesh-ai-multi-tenant-hmac-sha256-signing-secret-2026}") String secret,
            @Value("${trustmesh.jwt.expiration-seconds:86400}") long expirationSeconds
    ) {
        this.objectMapper = objectMapper;
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.expirationSeconds = expirationSeconds;
    }

    public String generateToken(AuthenticatedUser user) {
        try {
            String headerJson = objectMapper.writeValueAsString(Map.of(
                    "alg", "HS256",
                    "typ", "JWT"
            ));

            Instant now = Instant.now();
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("sub", String.valueOf(user.userId()));
            claims.put("userId", user.userId());
            claims.put("orgId", user.orgId());
            claims.put("orgName", user.orgName());
            claims.put("orgSlug", user.orgSlug());
            claims.put("role", user.role().name());
            claims.put("email", user.email());
            claims.put("fullName", user.fullName());
            claims.put("iat", now.getEpochSecond());
            claims.put("exp", now.plusSeconds(expirationSeconds).getEpochSecond());

            String payloadJson = objectMapper.writeValueAsString(claims);

            String headerEncoded = URL_ENCODER.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8));
            String payloadEncoded = URL_ENCODER.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
            String signingInput = headerEncoded + "." + payloadEncoded;
            String signatureEncoded = signHmacSha256(signingInput);

            return signingInput + "." + signatureEncoded;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to generate JWT", e);
        }
    }

    public AuthenticatedUser parseAndVerify(String token) {
        if (token == null || token.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing JWT token");
        }

        String[] parts = token.trim().split("\\.");
        if (parts.length != 3) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Malformed JWT token");
        }

        String signingInput = parts[0] + "." + parts[1];
        String expectedSignature = signHmacSha256(signingInput);

        if (!MessageDigest.isEqual(
                expectedSignature.getBytes(StandardCharsets.UTF_8),
                parts[2].getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid JWT signature");
        }

        try {
            byte[] headerBytes = URL_DECODER.decode(parts[0]);
            JsonNode headerNode = objectMapper.readTree(headerBytes);
            if (!"HS256".equals(headerNode.path("alg").asText(""))) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unsupported JWT algorithm");
            }

            byte[] payloadBytes = URL_DECODER.decode(parts[1]);
            JsonNode node = objectMapper.readTree(payloadBytes);

            long exp = node.path("exp").asLong(0);
            if (exp <= Instant.now().getEpochSecond()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "JWT token has expired");
            }

            Long userId = node.path("userId").asLong();
            Long orgId = node.path("orgId").asLong();
            String orgName = node.path("orgName").asText("");
            String orgSlug = node.path("orgSlug").asText("");
            Role role = Role.valueOf(node.path("role").asText(""));
            String email = node.path("email").asText("");
            String fullName = node.path("fullName").asText("");

            if (userId <= 0 || orgId <= 0 || email.isBlank()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Incomplete JWT claims");
            }

            return new AuthenticatedUser(userId, orgId, orgName, orgSlug, role, email, fullName);
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unable to parse JWT claims");
        }
    }

    private String signHmacSha256(String signingInput) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            byte[] sig = mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8));
            return URL_ENCODER.encodeToString(sig);
        } catch (Exception e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }
}
