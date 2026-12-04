package com.retailhigh.common;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class UuidV7GeneratorTest {

    @Test
    void generatesRfc9562Version7AndVariant2Bits() {
        long fixedMillis = 1_765_000_000_123L;
        UuidV7Generator generator = new UuidV7Generator(() -> fixedMillis, new SecureRandom());

        UUID uuid = generator.nextUuid();

        assertThat(uuid.version()).isEqualTo(7);
        assertThat(uuid.variant()).isEqualTo(2);
        assertThat(uuid.getMostSignificantBits() >>> 16).isEqualTo(fixedMillis);
        assertThat(uuid.getMostSignificantBits() & 0x0FFFL).isZero();
    }

    @Test
    void maintainsMonotonicOrderAcross4096IdsWithinSameMillisecondAndAdvancesOnOverflow() {
        long fixedMillis = 1_765_000_000_500L;
        UuidV7Generator generator = new UuidV7Generator(() -> fixedMillis, new SecureRandom());

        List<UUID> ids = new ArrayList<>(4_100);
        for (int i = 0; i < 4_100; i++) {
            ids.add(generator.nextUuid());
        }

        for (int i = 0; i < 4_096; i++) {
            UUID id = ids.get(i);
            assertThat(id.getMostSignificantBits() >>> 16).isEqualTo(fixedMillis);
            assertThat(id.getMostSignificantBits() & 0x0FFFL).isEqualTo(i);
        }

        for (int i = 4_096; i < 4_100; i++) {
            UUID id = ids.get(i);
            assertThat(id.getMostSignificantBits() >>> 16).isEqualTo(fixedMillis + 1L);
            assertThat(id.getMostSignificantBits() & 0x0FFFL).isEqualTo(i - 4_096);
        }

        for (int i = 1; i < ids.size(); i++) {
            assertThat(ids.get(i).getMostSignificantBits())
                    .isGreaterThan(ids.get(i - 1).getMostSignificantBits());
        }
    }

    @Test
    void clampsBackwardClockDriftWithoutRegressing() {
        AtomicLong clock = new AtomicLong(1_765_000_001_000L);
        UuidV7Generator generator = new UuidV7Generator(clock::get, new SecureRandom());

        UUID first = generator.nextUuid();
        clock.set(1_765_000_000_000L);
        UUID second = generator.nextUuid();

        assertThat(second.getMostSignificantBits() >>> 16).isEqualTo(1_765_000_001_000L);
        assertThat(second.getMostSignificantBits() & 0x0FFFL).isEqualTo(1L);
        assertThat(second.getMostSignificantBits()).isGreaterThan(first.getMostSignificantBits());
    }

    @Test
    void generatesUniqueIdsUnderMultiThreadedContention() throws Exception {
        UuidV7Generator generator = new UuidV7Generator();
        int threads = 8;
        int perThread = 1_000;
        Set<UUID> generated = new HashSet<>(threads * perThread);

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            List<Callable<List<UUID>>> tasks = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                tasks.add(() -> {
                    List<UUID> local = new ArrayList<>(perThread);
                    for (int i = 0; i < perThread; i++) {
                        local.add(generator.nextUuid());
                    }
                    return local;
                });
            }
            for (Future<List<UUID>> future : executor.invokeAll(tasks)) {
                List<UUID> batch = future.get();
                for (UUID id : batch) {
                    assertThat(id.version()).isEqualTo(7);
                    assertThat(id.variant()).isEqualTo(2);
                    assertThat(generated.add(id)).isTrue();
                }
            }
        }

        assertThat(generated).hasSize(threads * perThread);
    }
}
