package com.retailhigh.security;

import com.retailhigh.common.UuidV7Generator;
import com.retailhigh.config.JwtProperties;
import com.retailhigh.entity.UserRole;
import com.retailhigh.exception.InvalidAccessTokenException;
import com.retailhigh.service.auth.AccessTokenClaims;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JjwtAccessTokenServiceTest {

    private static final String TEST_SECRET_BASE64 = "K7x9mP2vQ8wL4nR6tY1uB3cF5hJ0kM8pZ2qW4eR6tY8=";
    private static final String TEST_SECRET_BASE64URL = "K7x9mP2vQ8wL4nR6tY1uB3cF5hJ0kM8pZ2qW4eR6tY8";
    private static final String OTHER_SECRET_BASE64 = "Z9y8x7w6v5u4t3s2r1q0p9o8n7m6l5k4j3i2h1g0f9e=";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void validatesHs256SecretAtStartupAndRejectsWeakOrPassphraseSecrets() {
        assertThat(JwtProperties.validateAndBuildSigningKey(TEST_SECRET_BASE64).getEncoded()).hasSize(32);
        assertThat(JwtProperties.validateAndBuildSigningKey(TEST_SECRET_BASE64URL).getEncoded()).hasSize(32);

        assertThatThrownBy(() -> JwtProperties.validateAndBuildSigningKey(null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> JwtProperties.validateAndBuildSigningKey("   "))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> JwtProperties.validateAndBuildSigningKey("my plain text passphrase that is long enough"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> JwtProperties.validateAndBuildSigningKey("c2hvcnQtMTYtYnl0ZS1rZXk="))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> JwtProperties.validateAndBuildSigningKey(
                Base64.getEncoder().encodeToString(new byte[32])))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void issuesAndValidatesJwtWithEpochSecondNumericDatesAndOmitsNullStoreId() {
        Instant fixedNow = Instant.parse("2026-12-02T09:15:30.987Z");
        Clock fixedClock = Clock.fixed(fixedNow, ZoneOffset.UTC);
        JwtProperties properties = new JwtProperties(TEST_SECRET_BASE64, 900L, 7L, "retailhigh");
        JjwtAccessTokenService service = new JjwtAccessTokenService(properties, new UuidV7Generator(), fixedClock);

        UUID userId = UuidV7Generator.generate();
        UUID storeId = UuidV7Generator.generate();

        String managerJwt = service.issueAccessToken(userId, UserRole.STORE_MANAGER, storeId, 3L);

        // Decode raw JWT payload directly to verify Unix epoch seconds and Jackson 3 output
        String[] parts = managerJwt.split("\\.");
        assertThat(parts).hasSize(3);
        String payloadJson = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        Map<String, Object> rawPayload = jsonMapper.readValue(payloadJson, Map.class);

        long expectedIat = fixedNow.getEpochSecond();
        long expectedExp = expectedIat + 900L;
        assertThat(rawPayload.get("iat")).isInstanceOf(Number.class);
        assertThat(rawPayload.get("exp")).isInstanceOf(Number.class);
        assertThat(((Number) rawPayload.get("iat")).longValue()).isEqualTo(expectedIat);
        assertThat(((Number) rawPayload.get("exp")).longValue()).isEqualTo(expectedExp);
        assertThat(rawPayload.get("typ")).isEqualTo("access");
        assertThat(rawPayload.get("iss")).isEqualTo("retailhigh");
        assertThat(rawPayload.get("sub")).isEqualTo(userId.toString());
        assertThat(rawPayload.get("role")).isEqualTo("STORE_MANAGER");
        assertThat(rawPayload.get("store_id")).isEqualTo(storeId.toString());
        assertThat(((Number) rawPayload.get("ver")).longValue()).isEqualTo(3L);

        AccessTokenClaims parsed = service.parseAndValidateAccessToken(managerJwt);
        assertThat(parsed.userId()).isEqualTo(userId);
        assertThat(parsed.jti().version()).isEqualTo(7);
        assertThat(parsed.role()).isEqualTo(UserRole.STORE_MANAGER);
        assertThat(parsed.storeId()).isEqualTo(storeId);
        assertThat(parsed.tokenVersion()).isEqualTo(3L);
        assertThat(parsed.issuedAt()).isEqualTo(Instant.ofEpochSecond(expectedIat));
        assertThat(parsed.expiresAt()).isEqualTo(Instant.ofEpochSecond(expectedExp));

        // Null store_id for ADMIN / CUSTOMER must be omitted from payload and parsed as null
        String adminJwt = service.issueAccessToken(userId, UserRole.ADMIN, null, 1L);
        Map<String, Object> adminRawPayload = jsonMapper.readValue(
                new String(Base64.getUrlDecoder().decode(adminJwt.split("\\.")[1]), StandardCharsets.UTF_8),
                Map.class
        );
        assertThat(adminRawPayload).doesNotContainKey("store_id");
        assertThat(service.parseAndValidateAccessToken(adminJwt).storeId()).isNull();
    }

    @Test
    void rejectsExpiredTamperedWrongTypeMalformedAndDuplicateKeyTokens() throws Exception {
        Instant t0 = Instant.parse("2026-12-02T09:00:00Z");
        JwtProperties properties = new JwtProperties(TEST_SECRET_BASE64, 900L, 7L, "retailhigh");
        JjwtAccessTokenService issuerService = new JjwtAccessTokenService(
                properties, new UuidV7Generator(), Clock.fixed(t0, ZoneOffset.UTC)
        );
        JjwtAccessTokenService expiredClockService = new JjwtAccessTokenService(
                properties, new UuidV7Generator(), Clock.fixed(t0.plusSeconds(901L), ZoneOffset.UTC)
        );
        JjwtAccessTokenService otherKeyService = new JjwtAccessTokenService(
                new JwtProperties(OTHER_SECRET_BASE64, 900L, 7L, "retailhigh"),
                new UuidV7Generator(),
                Clock.fixed(t0, ZoneOffset.UTC)
        );

        UUID userId = UuidV7Generator.generate();
        String validToken = issuerService.issueAccessToken(userId, UserRole.STAFF, UuidV7Generator.generate(), 1L);

        assertThatThrownBy(() -> expiredClockService.parseAndValidateAccessToken(validToken))
                .isInstanceOf(InvalidAccessTokenException.class);

        assertThatThrownBy(() -> otherKeyService.parseAndValidateAccessToken(validToken))
                .isInstanceOf(InvalidAccessTokenException.class);

        // Wrong typ claim
        String wrongTypJwt = Jwts.builder()
                .json(new Jackson3JwtSerializer(jsonMapper))
                .issuer("retailhigh")
                .subject(userId.toString())
                .id(UuidV7Generator.generate().toString())
                .issuedAt(Date.from(t0))
                .expiration(Date.from(t0.plusSeconds(900)))
                .claim("typ", "refresh")
                .claim("role", "STAFF")
                .claim("ver", 1L)
                .signWith(properties.signingKey(), Jwts.SIG.HS256)
                .compact();
        assertThatThrownBy(() -> issuerService.parseAndValidateAccessToken(wrongTypJwt))
                .isInstanceOf(InvalidAccessTokenException.class);

        // Malformed store_id claim
        String badStoreJwt = Jwts.builder()
                .json(new Jackson3JwtSerializer(jsonMapper))
                .issuer("retailhigh")
                .subject(userId.toString())
                .id(UuidV7Generator.generate().toString())
                .issuedAt(Date.from(t0))
                .expiration(Date.from(t0.plusSeconds(900)))
                .claim("typ", "access")
                .claim("role", "STAFF")
                .claim("store_id", "not-a-uuid")
                .claim("ver", 1L)
                .signWith(properties.signingKey(), Jwts.SIG.HS256)
                .compact();
        assertThatThrownBy(() -> issuerService.parseAndValidateAccessToken(badStoreJwt))
                .isInstanceOf(InvalidAccessTokenException.class);

        // Unknown role claim (e.g. legacy STORE_STAFF)
        String unknownRoleJwt = Jwts.builder()
                .json(new Jackson3JwtSerializer(jsonMapper))
                .issuer("retailhigh")
                .subject(userId.toString())
                .id(UuidV7Generator.generate().toString())
                .issuedAt(Date.from(t0))
                .expiration(Date.from(t0.plusSeconds(900)))
                .claim("typ", "access")
                .claim("role", "STORE_STAFF")
                .claim("ver", 1L)
                .signWith(properties.signingKey(), Jwts.SIG.HS256)
                .compact();
        assertThatThrownBy(() -> issuerService.parseAndValidateAccessToken(unknownRoleJwt))
                .isInstanceOf(InvalidAccessTokenException.class);

        // ver < 1
        String zeroVerJwt = Jwts.builder()
                .json(new Jackson3JwtSerializer(jsonMapper))
                .issuer("retailhigh")
                .subject(userId.toString())
                .id(UuidV7Generator.generate().toString())
                .issuedAt(Date.from(t0))
                .expiration(Date.from(t0.plusSeconds(900)))
                .claim("typ", "access")
                .claim("role", "ADMIN")
                .claim("ver", 0L)
                .signWith(properties.signingKey(), Jwts.SIG.HS256)
                .compact();
        assertThatThrownBy(() -> issuerService.parseAndValidateAccessToken(zeroVerJwt))
                .isInstanceOf(InvalidAccessTokenException.class);

        // exp <= iat
        String nonIncreasingExpJwt = Jwts.builder()
                .json(new Jackson3JwtSerializer(jsonMapper))
                .issuer("retailhigh")
                .subject(userId.toString())
                .id(UuidV7Generator.generate().toString())
                .issuedAt(Date.from(t0))
                .expiration(Date.from(t0))
                .claim("typ", "access")
                .claim("role", "ADMIN")
                .claim("ver", 1L)
                .signWith(properties.signingKey(), Jwts.SIG.HS256)
                .compact();
        assertThatThrownBy(() -> issuerService.parseAndValidateAccessToken(nonIncreasingExpJwt))
                .isInstanceOf(InvalidAccessTokenException.class);

        // Duplicate JSON keys rejected by STRICT_DUPLICATE_DETECTION
        String headerB64 = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"HS256\"}".getBytes(StandardCharsets.UTF_8));
        String duplicatePayloadJson = String.format(
                "{\"iss\":\"retailhigh\",\"sub\":\"%s\",\"jti\":\"%s\",\"iat\":%d,\"exp\":%d,\"typ\":\"access\",\"role\":\"CUSTOMER\",\"role\":\"ADMIN\",\"ver\":1}",
                userId, UuidV7Generator.generate(), t0.getEpochSecond(), t0.plusSeconds(900).getEpochSecond()
        );
        String payloadB64 = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(duplicatePayloadJson.getBytes(StandardCharsets.UTF_8));
        String signingInput = headerB64 + "." + payloadB64;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(Base64.getDecoder().decode(TEST_SECRET_BASE64), "HmacSHA256"));
        String sigB64 = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));
        String duplicateKeyJwt = signingInput + "." + sigB64;

        assertThatThrownBy(() -> issuerService.parseAndValidateAccessToken(duplicateKeyJwt))
                .isInstanceOf(InvalidAccessTokenException.class);
    }
}
