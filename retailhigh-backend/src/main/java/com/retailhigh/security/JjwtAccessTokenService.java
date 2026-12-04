package com.retailhigh.security;

import com.retailhigh.common.UuidV7Generator;
import com.retailhigh.config.JwtProperties;
import com.retailhigh.entity.UserRole;
import com.retailhigh.exception.InvalidAccessTokenException;
import com.retailhigh.service.auth.AccessTokenClaims;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Service;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Objects;
import java.util.UUID;

@Service
public class JjwtAccessTokenService implements JwtService {

    public static final String CLAIM_TOKEN_TYPE = "typ";
    public static final String ACCESS_TOKEN_TYPE = "access";
    public static final String CLAIM_ROLE = "role";
    public static final String CLAIM_STORE_ID = "store_id";
    public static final String CLAIM_TOKEN_VERSION = "ver";
    private static final String EXPECTED_ALG = "HS256";

    private final JwtProperties jwtProperties;
    private final UuidV7Generator uuidV7Generator;
    private final Clock clock;
    private final Jackson3JwtSerializer jwtSerializer;
    private final Jackson3JwtDeserializer jwtDeserializer;

    public JjwtAccessTokenService(
            JwtProperties jwtProperties,
            UuidV7Generator uuidV7Generator,
            Clock clock
    ) {
        this.jwtProperties = Objects.requireNonNull(jwtProperties, "jwtProperties must not be null");
        this.uuidV7Generator = Objects.requireNonNull(uuidV7Generator, "uuidV7Generator must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");

        JsonMapper jwtJsonMapper = JsonMapper.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .build();
        this.jwtSerializer = new Jackson3JwtSerializer(jwtJsonMapper);
        this.jwtDeserializer = new Jackson3JwtDeserializer(jwtJsonMapper);
    }

    @Override
    public String issueAccessToken(UUID userId, UserRole role, UUID storeId, long tokenVersion) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(role, "role must not be null");
        if (tokenVersion < 1L) {
            throw new IllegalArgumentException("tokenVersion must be >= 1");
        }

        Instant issuedAt = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = issuedAt.plusSeconds(jwtProperties.getAccessTtlSeconds());
        UUID jti = uuidV7Generator.nextUuid();

        JwtBuilder builder = Jwts.builder()
                .json(jwtSerializer)
                .issuer(jwtProperties.getIssuer())
                .subject(userId.toString())
                .id(jti.toString())
                .issuedAt(issuedAt.getEpochSecond() > 0 ? Date.from(issuedAt) : new Date(0))
                .expiration(Date.from(expiresAt))
                .claim(CLAIM_TOKEN_TYPE, ACCESS_TOKEN_TYPE)
                .claim(CLAIM_ROLE, role.name())
                .claim(CLAIM_TOKEN_VERSION, tokenVersion);

        if (storeId != null) {
            builder.claim(CLAIM_STORE_ID, storeId.toString());
        }

        return builder
                .signWith(jwtProperties.signingKey(), Jwts.SIG.HS256)
                .compact();
    }

    @Override
    public AccessTokenClaims parseAndValidateAccessToken(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidAccessTokenException("Access token must not be blank");
        }

        final Jws<Claims> jws;
        try {
            jws = Jwts.parser()
                    .json(jwtDeserializer)
                    .verifyWith(jwtProperties.signingKey())
                    .requireIssuer(jwtProperties.getIssuer())
                    .clock(() -> Date.from(clock.instant()))
                    .build()
                    .parseSignedClaims(token);
        } catch (JwtException | IllegalArgumentException ex) {
            throw new InvalidAccessTokenException("Invalid or expired access token", ex);
        }

        if (!EXPECTED_ALG.equals(jws.getHeader().getAlgorithm())) {
            throw new InvalidAccessTokenException("Unexpected JWT signature algorithm");
        }

        Claims claims = jws.getPayload();

        Object rawType = claims.get(CLAIM_TOKEN_TYPE);
        if (!(rawType instanceof String tokenType) || !ACCESS_TOKEN_TYPE.equals(tokenType)) {
            throw new InvalidAccessTokenException("Invalid access token type");
        }

        UUID userId = parseRequiredUuid(claims.getSubject(), "sub");
        UUID jti = parseRequiredUuid(claims.getId(), "jti");
        UserRole role = parseRole(claims.get(CLAIM_ROLE));
        UUID storeId = parseOptionalStoreId(claims);
        long tokenVersion = parseTokenVersion(claims.get(CLAIM_TOKEN_VERSION));

        if (!(claims.get("iat") instanceof Number) || !(claims.get("exp") instanceof Number)) {
            throw new InvalidAccessTokenException("Access token iat and exp claims must be numeric");
        }
        Date issuedAtDate = claims.getIssuedAt();
        Date expiresAtDate = claims.getExpiration();
        if (issuedAtDate == null || expiresAtDate == null) {
            throw new InvalidAccessTokenException("Access token must contain iat and exp claims");
        }

        Instant issuedAt = issuedAtDate.toInstant();
        Instant expiresAt = expiresAtDate.toInstant();
        if (!expiresAt.isAfter(issuedAt)) {
            throw new InvalidAccessTokenException("Access token exp must be strictly after iat");
        }

        return new AccessTokenClaims(userId, jti, role, storeId, tokenVersion, issuedAt, expiresAt);
    }

    private static UUID parseRequiredUuid(String raw, String claimName) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidAccessTokenException("Missing required claim: " + claimName);
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            throw new InvalidAccessTokenException("Malformed UUID in claim: " + claimName, ex);
        }
    }

    private static UserRole parseRole(Object rawRole) {
        if (!(rawRole instanceof String roleName) || roleName.isBlank()) {
            throw new InvalidAccessTokenException("Missing or invalid role claim");
        }
        try {
            return UserRole.valueOf(roleName);
        } catch (IllegalArgumentException ex) {
            throw new InvalidAccessTokenException("Unknown role claim", ex);
        }
    }

    private static UUID parseOptionalStoreId(Claims claims) {
        if (!claims.containsKey(CLAIM_STORE_ID)) {
            return null;
        }
        Object rawStoreId = claims.get(CLAIM_STORE_ID);
        if (rawStoreId == null) {
            return null;
        }
        if (!(rawStoreId instanceof String storeIdStr) || storeIdStr.isBlank()) {
            throw new InvalidAccessTokenException("Malformed store_id claim");
        }
        try {
            return UUID.fromString(storeIdStr);
        } catch (IllegalArgumentException ex) {
            throw new InvalidAccessTokenException("Malformed UUID in store_id claim", ex);
        }
    }

    private static long parseTokenVersion(Object rawVersion) {
        if (rawVersion instanceof Integer i) {
            return requireAtLeastOne(i.longValue());
        }
        if (rawVersion instanceof Long l) {
            return requireAtLeastOne(l);
        }
        throw new InvalidAccessTokenException("Missing or non-integer ver claim");
    }

    private static long requireAtLeastOne(long version) {
        if (version < 1L) {
            throw new InvalidAccessTokenException("Access token ver claim must be >= 1");
        }
        return version;
    }
}
