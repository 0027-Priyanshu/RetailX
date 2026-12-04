package com.retailhigh;

import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.repository.jpa.UserJpaRepository;
import com.retailhigh.security.PasswordHashingService;
import com.retailhigh.service.auth.AuthService;
import com.retailhigh.service.auth.AuthTokenResult;
import com.retailhigh.service.auth.RefreshResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class RefreshTokenConcurrencyIntegrationTests {

    @Autowired
    private AuthService authService;

    @Autowired
    private UserJpaRepository userJpaRepository;

    @Autowired
    private PasswordHashingService passwordHashingService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<UUID> createdUserIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (UUID userId : createdUserIds) {
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
        }
        createdUserIds.clear();
    }

    @Test
    void concurrentRefreshAttemptsSerializeOnRowLockAndRevokeCompromisedFamily() throws Exception {
        UserEntity user = new UserEntity(
                "race.user@retailhigh.in",
                "Race User",
                passwordHashingService.hash("StrongPass#2026!"),
                UserRole.CUSTOMER,
                null
        );
        userJpaRepository.saveAndFlush(user);
        createdUserIds.add(user.getId());

        AuthTokenResult loginResult = authService.login(user.getEmail(), "StrongPass#2026!");
        String contestedRefreshToken = loginResult.refreshToken();

        int threadCount = 8;
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<RefreshResult>> futures = new ArrayList<>(threadCount);

        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                Callable<RefreshResult> task = () -> {
                    readyLatch.countDown();
                    assertThat(startLatch.await(5, TimeUnit.SECONDS)).isTrue();
                    return authService.rotateRefreshToken(contestedRefreshToken);
                };
                futures.add(executor.submit(task));
            }

            assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
            startLatch.countDown();

            int rotatedCount = 0;
            int replayDetectedCount = 0;
            String winnerRefreshToken = null;

            for (Future<RefreshResult> future : futures) {
                RefreshResult outcome = future.get(15, TimeUnit.SECONDS);
                if (outcome instanceof RefreshResult.Rotated rotated) {
                    rotatedCount++;
                    winnerRefreshToken = rotated.tokens().refreshToken();
                } else if (outcome instanceof RefreshResult.ReplayDetected) {
                    replayDetectedCount++;
                }
            }

            assertThat(rotatedCount).isEqualTo(1);
            assertThat(replayDetectedCount).isEqualTo(threadCount - 1);
            assertThat(winnerRefreshToken).isNotNull();

            // Every session in the compromised family must now be revoked in PostgreSQL
            Integer activeSessions = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM refresh_token_sessions WHERE user_id = ? AND revoked_at IS NULL",
                    Integer.class,
                    user.getId()
            );
            assertThat(activeSessions).isZero();

            // Even the winner's new child refresh token must now be rejected as replay detected
            assertThat(authService.rotateRefreshToken(winnerRefreshToken))
                    .isInstanceOf(RefreshResult.ReplayDetected.class);
        }
    }
}
