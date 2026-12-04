package com.retailhigh.security;

import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.springframework.stereotype.Service;

import java.nio.CharBuffer;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

@Service
public class Argon2PasswordHashingService implements PasswordHashingService {

    public static final int SALT_LENGTH_BYTES = 16;
    public static final int HASH_LENGTH_BYTES = 32;
    public static final int PARALLELISM = 1;
    public static final int MEMORY_KIB = 65_536;
    public static final int ITERATIONS = 3;

    private static final int MAX_MEMORY_KIB = 1_048_576;
    private static final int MAX_ITERATIONS = 100;
    private static final int MAX_PARALLELISM = 64;
    private static final int MAX_HASH_LENGTH_BYTES = 256;

    private final SecureRandom secureRandom = new SecureRandom();
    private final Base64.Encoder b64Encoder = Base64.getEncoder().withoutPadding();
    private final Base64.Decoder b64Decoder = Base64.getDecoder();

    @Override
    public String hash(CharSequence rawPassword) {
        Objects.requireNonNull(rawPassword, "rawPassword must not be null");
        byte[] salt = new byte[SALT_LENGTH_BYTES];
        secureRandom.nextBytes(salt);
        byte[] hash = new byte[HASH_LENGTH_BYTES];
        char[] chars = toCharArray(rawPassword);
        try {
            Argon2Parameters parameters = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withSalt(salt)
                    .withParallelism(PARALLELISM)
                    .withMemoryAsKB(MEMORY_KIB)
                    .withIterations(ITERATIONS)
                    .build();

            Argon2BytesGenerator generator = new Argon2BytesGenerator();
            generator.init(parameters);
            generator.generateBytes(chars, hash);

            return "$argon2id$v=" + Argon2Parameters.ARGON2_VERSION_13
                    + "$m=" + MEMORY_KIB + ",t=" + ITERATIONS + ",p=" + PARALLELISM
                    + "$" + b64Encoder.encodeToString(salt)
                    + "$" + b64Encoder.encodeToString(hash);
        } finally {
            Arrays.fill(chars, '\0');
            Arrays.fill(hash, (byte) 0);
            Arrays.fill(salt, (byte) 0);
        }
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedHash) {
        if (rawPassword == null || encodedHash == null || encodedHash.isBlank()) {
            return false;
        }

        ParsedArgon2Hash parsed = parsePhcHash(encodedHash);
        if (parsed == null) {
            return false;
        }

        char[] chars = toCharArray(rawPassword);
        byte[] actualHash = new byte[parsed.hash().length];
        try {
            Argon2Parameters parameters = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withSalt(parsed.salt())
                    .withParallelism(parsed.parallelism())
                    .withMemoryAsKB(parsed.memoryKiB())
                    .withIterations(parsed.iterations())
                    .build();

            Argon2BytesGenerator generator = new Argon2BytesGenerator();
            generator.init(parameters);
            generator.generateBytes(chars, actualHash);

            return MessageDigest.isEqual(parsed.hash(), actualHash);
        } finally {
            Arrays.fill(chars, '\0');
            Arrays.fill(actualHash, (byte) 0);
            Arrays.fill(parsed.salt(), (byte) 0);
            Arrays.fill(parsed.hash(), (byte) 0);
        }
    }

    private ParsedArgon2Hash parsePhcHash(String encodedHash) {
        String[] parts = encodedHash.split("\\$", -1);
        if (parts.length != 6 || !parts[0].isEmpty() || !"argon2id".equals(parts[1])) {
            return null;
        }
        if (!("v=" + Argon2Parameters.ARGON2_VERSION_13).equals(parts[2])) {
            return null;
        }

        String[] paramParts = parts[3].split(",", -1);
        if (paramParts.length != 3) {
            return null;
        }

        Integer memory = parseTaggedPositiveInt(paramParts[0], "m=", MAX_MEMORY_KIB);
        Integer iterations = parseTaggedPositiveInt(paramParts[1], "t=", MAX_ITERATIONS);
        Integer parallelism = parseTaggedPositiveInt(paramParts[2], "p=", MAX_PARALLELISM);
        if (memory == null || iterations == null || parallelism == null) {
            return null;
        }

        if (parts[4].isEmpty() || parts[5].isEmpty()) {
            return null;
        }

        try {
            byte[] salt = b64Decoder.decode(parts[4]);
            byte[] hash = b64Decoder.decode(parts[5]);
            if (salt.length == 0 || hash.length == 0 || hash.length > MAX_HASH_LENGTH_BYTES) {
                return null;
            }
            return new ParsedArgon2Hash(memory, iterations, parallelism, salt, hash);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static Integer parseTaggedPositiveInt(String token, String prefix, int maxAllowed) {
        if (!token.startsWith(prefix)) {
            return null;
        }
        try {
            int value = Integer.parseInt(token.substring(prefix.length()));
            if (value <= 0 || value > maxAllowed) {
                return null;
            }
            return value;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static char[] toCharArray(CharSequence rawPassword) {
        if (rawPassword instanceof String str) {
            return str.toCharArray();
        }
        CharBuffer buffer = CharBuffer.wrap(rawPassword);
        char[] chars = new char[buffer.remaining()];
        buffer.get(chars);
        return chars;
    }

    private record ParsedArgon2Hash(
            int memoryKiB,
            int iterations,
            int parallelism,
            byte[] salt,
            byte[] hash
    ) {
    }
}
