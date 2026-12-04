package com.retailhigh.common;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Thread-safe RFC 9562 UUIDv7 generator using a 48-bit millisecond timestamp,
 * a monotonic 12-bit sequence counter (rand_a) with backward-clock clamping and
 * logical millisecond overflow advancement, and 62 bits of cryptographic randomness (rand_b).
 */
@Component
public class UuidV7Generator {

    private static final int MAX_SEQUENCE = 0x0FFF;
    private static final UuidV7Generator DEFAULT_INSTANCE =
            new UuidV7Generator(System::currentTimeMillis, new SecureRandom());

    private final LongSupplier clockMillis;
    private final SecureRandom random;

    private long lastTimestamp = -1L;
    private int sequence = 0;

    public UuidV7Generator() {
        this(System::currentTimeMillis, new SecureRandom());
    }

    public UuidV7Generator(LongSupplier clockMillis, SecureRandom random) {
        this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis must not be null");
        this.random = Objects.requireNonNull(random, "random must not be null");
    }

    public static UUID generate() {
        return DEFAULT_INSTANCE.nextUuid();
    }

    public UUID nextUuid() {
        final long timestamp;
        final int seq;
        synchronized (this) {
            long current = clockMillis.getAsLong();
            if (current < lastTimestamp) {
                current = lastTimestamp;
            }
            if (current == lastTimestamp) {
                if (sequence >= MAX_SEQUENCE) {
                    lastTimestamp = current + 1L;
                    sequence = 0;
                } else {
                    sequence++;
                }
            } else {
                lastTimestamp = current;
                sequence = 0;
            }
            timestamp = lastTimestamp;
            seq = sequence;
        }

        long msb = ((timestamp & 0xFFFFFFFFFFFFL) << 16)
                | 0x7000L
                | (seq & 0x0FFFL);
        long lsb = (random.nextLong() & 0x3FFFFFFFFFFFFFFFL)
                | 0x8000000000000000L;
        return new UUID(msb, lsb);
    }
}
