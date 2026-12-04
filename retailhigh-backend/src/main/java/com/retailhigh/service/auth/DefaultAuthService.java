package com.retailhigh.service.auth;

import com.retailhigh.common.UuidV7Generator;
import com.retailhigh.config.JwtProperties;
import com.retailhigh.entity.UserEntity;
import com.retailhigh.exception.InvalidCredentialsException;
import com.retailhigh.repository.jdbc.RefreshTokenSessionJdbcRepository;
import com.retailhigh.repository.jdbc.RefreshTokenSessionRow;
import com.retailhigh.repository.jdbc.UserAuthJdbcRepository;
import com.retailhigh.repository.jpa.UserJpaRepository;
import com.retailhigh.security.JwtService;
import com.retailhigh.security.PasswordHashingService;
import com.retailhigh.security.RefreshTokenGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class DefaultAuthService implements AuthService {

    private static final Logger log = LoggerFactory.getLogger(DefaultAuthService.class);
    private static final String LOGOUT_ALL_REASON = "LOGOUT_ALL";
    private static final String DUMMY_ARGON2_HASH =
            "$argon2id$v=19$m=65536,t=3,p=1$AAAAAAAAAAAAAAAAAAAAAA$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";

    private final UserJpaRepository userJpaRepository;
    private final UserAuthJdbcRepository userAuthJdbcRepository;
    private final RefreshTokenSessionJdbcRepository refreshTokenSessionRepository;
    private final PasswordHashingService passwordHashingService;
    private final JwtService jwtService;
    private final RefreshTokenGenerator refreshTokenGenerator;
    private final UuidV7Generator uuidV7Generator;
    private final JwtProperties jwtProperties;

    public DefaultAuthService(
            UserJpaRepository userJpaRepository,
            UserAuthJdbcRepository userAuthJdbcRepository,
            RefreshTokenSessionJdbcRepository refreshTokenSessionRepository,
            PasswordHashingService passwordHashingService,
            JwtService jwtService,
            RefreshTokenGenerator refreshTokenGenerator,
            UuidV7Generator uuidV7Generator,
            JwtProperties jwtProperties
    ) {
        this.userJpaRepository = userJpaRepository;
        this.userAuthJdbcRepository = userAuthJdbcRepository;
        this.refreshTokenSessionRepository = refreshTokenSessionRepository;
        this.passwordHashingService = passwordHashingService;
        this.jwtService = jwtService;
        this.refreshTokenGenerator = refreshTokenGenerator;
        this.uuidV7Generator = uuidV7Generator;
        this.jwtProperties = jwtProperties;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AuthTokenResult login(String email, String rawPassword) {
        if (email == null || email.isBlank() || rawPassword == null || rawPassword.isEmpty()) {
            throw new InvalidCredentialsException("Invalid email or password");
        }

        String normalizedEmail = email.trim();
        Optional<UserEntity> maybeUser = userJpaRepository.findByEmailIgnoreCase(normalizedEmail);
        if (maybeUser.isEmpty()) {
            passwordHashingService.matches(rawPassword, DUMMY_ARGON2_HASH);
            throw new InvalidCredentialsException("Invalid email or password");
        }

        UserEntity user = maybeUser.get();
        if (!user.isActive()) {
            passwordHashingService.matches(rawPassword, DUMMY_ARGON2_HASH);
            throw new InvalidCredentialsException("Invalid email or password");
        }
        if (!passwordHashingService.matches(rawPassword, user.getPasswordHash())) {
            throw new InvalidCredentialsException("Invalid email or password");
        }

        refreshTokenSessionRepository.applyWriteTimeouts();

        UUID sessionId = uuidV7Generator.nextUuid();
        UUID familyId = uuidV7Generator.nextUuid();
        UUID jti = uuidV7Generator.nextUuid();
        String rawRefreshToken = refreshTokenGenerator.generateRawToken();
        String tokenHash = refreshTokenGenerator.sha256Hex(rawRefreshToken);

        refreshTokenSessionRepository.insertSession(
                sessionId,
                user.getId(),
                familyId,
                jti,
                tokenHash,
                Math.toIntExact(jwtProperties.getRefreshTtlDays())
        );

        String accessToken = jwtService.issueAccessToken(
                user.getId(),
                user.getRole(),
                user.getStoreId(),
                user.getTokenVersion()
        );

        return new AuthTokenResult(
                accessToken,
                rawRefreshToken,
                AuthTokenResult.BEARER_TOKEN_TYPE,
                jwtProperties.getAccessTtlSeconds(),
                new AuthUserSummary(
                        user.getId(),
                        user.getEmail(),
                        user.getFullName(),
                        user.getRole(),
                        user.getStoreId()
                )
        );
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RefreshResult rotateRefreshToken(String rawRefreshToken) {
        if (!refreshTokenGenerator.isValidFormat(rawRefreshToken)) {
            return new RefreshResult.InvalidToken();
        }

        refreshTokenSessionRepository.applyWriteTimeouts();

        String tokenHash = refreshTokenGenerator.sha256Hex(rawRefreshToken);
        Optional<RefreshTokenSessionRow> maybeSession =
                refreshTokenSessionRepository.findByTokenHashForUpdate(tokenHash);

        if (maybeSession.isEmpty()) {
            return new RefreshResult.InvalidToken();
        }

        RefreshTokenSessionRow session = maybeSession.get();
        if (session.revokedAt() != null) {
            int revokedCount = refreshTokenSessionRepository.revokeFamilyOnReplay(session.familyId());
            log.warn(
                    "Refresh token replay detected for userId={} familyId={}, revokedActiveFamilySessions={}",
                    session.userId(),
                    session.familyId(),
                    revokedCount
            );
            return new RefreshResult.ReplayDetected(session.familyId(), session.userId());
        }

        if (session.expired() || !session.userActive()) {
            return new RefreshResult.InvalidToken();
        }

        UUID newSessionId = uuidV7Generator.nextUuid();
        UUID newJti = uuidV7Generator.nextUuid();
        String newRawRefreshToken = refreshTokenGenerator.generateRawToken();
        String newTokenHash = refreshTokenGenerator.sha256Hex(newRawRefreshToken);

        refreshTokenSessionRepository.markRotated(session.id(), newJti);
        refreshTokenSessionRepository.insertSession(
                newSessionId,
                session.userId(),
                session.familyId(),
                newJti,
                newTokenHash,
                Math.toIntExact(jwtProperties.getRefreshTtlDays())
        );

        String accessToken = jwtService.issueAccessToken(
                session.userId(),
                session.role(),
                session.storeId(),
                session.tokenVersion()
        );

        return new RefreshResult.Rotated(new AuthTokenResult(
                accessToken,
                newRawRefreshToken,
                AuthTokenResult.BEARER_TOKEN_TYPE,
                jwtProperties.getAccessTtlSeconds(),
                new AuthUserSummary(
                        session.userId(),
                        session.email(),
                        session.fullName(),
                        session.role(),
                        session.storeId()
                )
        ));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void logout(String rawRefreshToken) {
        if (!refreshTokenGenerator.isValidFormat(rawRefreshToken)) {
            return;
        }
        refreshTokenSessionRepository.applyWriteTimeouts();
        String tokenHash = refreshTokenGenerator.sha256Hex(rawRefreshToken);
        refreshTokenSessionRepository.revokeSingleActiveSessionByHash(tokenHash);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void logoutAllSessions(UUID userId) {
        if (userId == null) {
            return;
        }
        refreshTokenSessionRepository.applyWriteTimeouts();
        int updatedUsers = userAuthJdbcRepository.incrementTokenVersion(userId);
        if (updatedUsers > 0) {
            refreshTokenSessionRepository.revokeAllActiveSessionsForUser(userId, LOGOUT_ALL_REASON);
        }
    }
}
