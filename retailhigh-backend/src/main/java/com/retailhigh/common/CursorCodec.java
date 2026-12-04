package com.retailhigh.common;

import com.retailhigh.config.CursorProperties;
import com.retailhigh.exception.BadRequestException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import javax.crypto.Mac;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Component
public class CursorCodec {

    public static final int CURRENT_VERSION = 1;
    public static final String EP_PRODUCTS_SEARCH = "products_search";
    public static final String EP_INVENTORY_LIST = "inventory_list";
    public static final String EP_ADMIN_SYNC_JOBS = "admin_sync_jobs";
    public static final String EP_STORES_LIST = "stores_list";

    private static final Base64.Encoder BASE64_URL_ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder BASE64_URL_DEC = Base64.getUrlDecoder();

    private final CursorProperties cursorProperties;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public CursorCodec(CursorProperties cursorProperties, JsonMapper jsonMapper, Clock clock) {
        this.cursorProperties = cursorProperties;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    public String encode(CursorPayload payload) {
        long exp = clock.instant().getEpochSecond() + cursorProperties.getTtlSeconds();
        return encodeWithExpiration(payload, exp);
    }

    public String encodeWithExpiration(CursorPayload payload, long expEpochSeconds) {
        ObjectNode root = jsonMapper.createObjectNode();
        root.put("v", CURRENT_VERSION);
        root.put("ep", payload.ep());
        root.put("exp", expEpochSeconds);
        root.put("sort", payload.sort());
        root.put("dir", payload.dir());
        if (payload.mode() != null) {
            root.put("mode", payload.mode());
        }
        if (payload.fuzzy() != null) {
            root.put("fuzzy", payload.fuzzy());
        }
        root.put("qh", payload.qh());
        ArrayNode keyArray = root.putArray("k");
        for (Object item : payload.k()) {
            if (item == null) {
                keyArray.addNull();
            } else if (item instanceof Integer i) {
                keyArray.add(i);
            } else if (item instanceof Long l) {
                keyArray.add(l);
            } else if (item instanceof BigDecimal bd) {
                keyArray.add(bd);
            } else if (item instanceof UUID u) {
                keyArray.add(u.toString());
            } else if (item instanceof LocalDate d) {
                keyArray.add(d.toString());
            } else {
                keyArray.add(item.toString());
            }
        }

        try {
            byte[] jsonBytes = jsonMapper.writeValueAsBytes(root);
            String payloadPart = BASE64_URL_ENC.encodeToString(jsonBytes);
            String sigPart = signPayloadPart(payloadPart);
            return payloadPart + "." + sigPart;
        } catch (JacksonException ex) {
            throw new IllegalStateException("Failed to serialize cursor payload", ex);
        }
    }

    public DecodedCursor decodeAndVerify(
            String token,
            String expectedEp,
            String expectedSort,
            String expectedDir,
            String expectedQh,
            String requestedMode,
            Boolean requestedFuzzy
    ) {
        DecodedCursor raw = decodeAndVerifyEnvelope(token, expectedEp);

        if (expectedSort != null && !expectedSort.equals(raw.sort())) {
            throw new BadRequestException("CURSOR_QUERY_MISMATCH", "Cursor sort does not match request");
        }
        if (expectedDir != null && !expectedDir.equals(raw.dir())) {
            throw new BadRequestException("CURSOR_QUERY_MISMATCH", "Cursor direction does not match request");
        }
        if (EP_PRODUCTS_SEARCH.equals(expectedEp)) {
            if (raw.mode() == null || raw.fuzzy() == null) {
                throw new BadRequestException("INVALID_CURSOR", "Cursor missing search mode metadata");
            }
            if (requestedMode != null && !"auto".equals(requestedMode) && !requestedMode.equals(raw.mode())) {
                throw new BadRequestException("CURSOR_QUERY_MISMATCH", "Cursor search mode does not match request");
            }
            if (requestedFuzzy != null && !requestedFuzzy.equals(raw.fuzzy())) {
                throw new BadRequestException("CURSOR_QUERY_MISMATCH", "Cursor fuzzy flag does not match request");
            }
        }
        if (!MessageDigest.isEqual(
                expectedQh.getBytes(StandardCharsets.UTF_8),
                raw.qh().getBytes(StandardCharsets.UTF_8))) {
            throw new BadRequestException("CURSOR_QUERY_MISMATCH", "Cursor does not match query parameters");
        }
        return raw;
    }

    public DecodedCursor decodeAndVerifyEnvelope(String token, String expectedEp) {
        if (token == null || token.isBlank()) {
            throw new BadRequestException("INVALID_CURSOR", "Cursor token is blank");
        }
        int dotIdx = token.indexOf('.');
        if (dotIdx <= 0 || dotIdx != token.lastIndexOf('.') || dotIdx == token.length() - 1) {
            throw new BadRequestException("INVALID_CURSOR", "Malformed cursor token");
        }
        String payloadPart = token.substring(0, dotIdx);
        String sigPart = token.substring(dotIdx + 1);

        byte[] providedSig;
        byte[] payloadBytes;
        try {
            providedSig = BASE64_URL_DEC.decode(sigPart);
            payloadBytes = BASE64_URL_DEC.decode(payloadPart);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_CURSOR", "Invalid cursor encoding");
        }

        byte[] expectedSig = computeHmac(payloadPart.getBytes(StandardCharsets.US_ASCII));
        if (!MessageDigest.isEqual(expectedSig, providedSig)) {
            throw new BadRequestException("INVALID_CURSOR", "Cursor signature verification failed");
        }

        JsonNode root;
        try {
            root = jsonMapper.readTree(payloadBytes);
        } catch (JacksonException ex) {
            throw new BadRequestException("INVALID_CURSOR", "Invalid cursor JSON payload");
        }
        if (!root.isObject()) {
            throw new BadRequestException("INVALID_CURSOR", "Invalid cursor payload structure");
        }

        JsonNode versionNode = root.get("v");
        if (versionNode == null || !versionNode.isIntegralNumber()) {
            throw new BadRequestException("INVALID_CURSOR", "Cursor missing version");
        }
        int version = versionNode.asInt();
        if (version != CURRENT_VERSION) {
            throw new BadRequestException("UNSUPPORTED_CURSOR_VERSION", "Unsupported cursor version: " + version);
        }

        String ep = requireString(root, "ep");
        if (!expectedEp.equals(ep)) {
            throw new BadRequestException("CURSOR_QUERY_MISMATCH", "Cursor endpoint mismatch");
        }

        JsonNode expNode = root.get("exp");
        if (expNode == null || !expNode.isIntegralNumber()) {
            throw new BadRequestException("INVALID_CURSOR", "Cursor missing expiration");
        }
        long exp = expNode.asLong();
        if (exp <= clock.instant().getEpochSecond()) {
            throw new BadRequestException("EXPIRED_CURSOR", "Cursor has expired");
        }

        String sort = requireString(root, "sort");
        String dir = requireString(root, "dir");
        String qh = requireString(root, "qh");
        String mode = root.has("mode") && !root.get("mode").isNull() ? requireString(root, "mode") : null;
        Boolean fuzzy = null;
        if (root.has("fuzzy") && !root.get("fuzzy").isNull()) {
            if (!root.get("fuzzy").isBoolean()) {
                throw new BadRequestException("INVALID_CURSOR", "Invalid cursor fuzzy flag");
            }
            fuzzy = root.get("fuzzy").asBoolean();
        }

        JsonNode keyNode = root.get("k");
        if (keyNode == null || !keyNode.isArray()) {
            throw new BadRequestException("INVALID_CURSOR", "Cursor missing keyset boundary");
        }

        return new DecodedCursor(version, ep, exp, sort, dir, mode, fuzzy, qh, keyNode);
    }

    public static String canonicalHash(Map<String, String> params) {
        TreeMap<String, String> sorted = new TreeMap<>(params);
        StringBuilder sb = new StringBuilder(256);
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            String k = entry.getKey();
            String v = entry.getValue();
            sb.append(k.length()).append(':').append(k).append('=');
            if (v == null) {
                sb.append("<null>");
            } else {
                sb.append(v.length()).append(':').append(v);
            }
            sb.append('|');
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static long toEpochMicros(Instant instant) {
        return Math.addExact(Math.multiplyExact(instant.getEpochSecond(), 1_000_000L), instant.getNano() / 1_000L);
    }

    public static Instant fromEpochMicros(long epochMicros) {
        long seconds = Math.floorDiv(epochMicros, 1_000_000L);
        long micros = Math.floorMod(epochMicros, 1_000_000L);
        return Instant.ofEpochSecond(seconds, micros * 1_000L);
    }

    public static void assertKeyArity(JsonNode keyArray, int expectedSize) {
        if (keyArray.size() != expectedSize) {
            throw new BadRequestException("INVALID_CURSOR", "Invalid cursor boundary arity");
        }
    }

    public static UUID readUuid(JsonNode node) {
        if (node == null || !node.isString()) {
            throw new BadRequestException("INVALID_CURSOR", "Invalid UUID in cursor boundary");
        }
        try {
            return UUID.fromString(node.asString());
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_CURSOR", "Invalid UUID in cursor boundary");
        }
    }

    public static int readInt(JsonNode node) {
        if (node == null || !node.isIntegralNumber()) {
            throw new BadRequestException("INVALID_CURSOR", "Invalid integer in cursor boundary");
        }
        return node.asInt();
    }

    public static long readLong(JsonNode node) {
        if (node == null || !node.isIntegralNumber()) {
            throw new BadRequestException("INVALID_CURSOR", "Invalid timestamp in cursor boundary");
        }
        return node.asLong();
    }

    public static BigDecimal readBigDecimal(JsonNode node) {
        if (node == null || !node.isNumber()) {
            throw new BadRequestException("INVALID_CURSOR", "Invalid numeric score in cursor boundary");
        }
        return node.decimalValue();
    }

    public static String readNonNullString(JsonNode node) {
        if (node == null || !node.isString()) {
            throw new BadRequestException("INVALID_CURSOR", "Invalid string in cursor boundary");
        }
        return node.asString();
    }

    public static LocalDate readNullableLocalDate(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isString()) {
            throw new BadRequestException("INVALID_CURSOR", "Invalid date in cursor boundary");
        }
        try {
            return LocalDate.parse(node.asString());
        } catch (DateTimeParseException ex) {
            throw new BadRequestException("INVALID_CURSOR", "Invalid ISO date in cursor boundary");
        }
    }

    private String signPayloadPart(String payloadPart) {
        byte[] sig = computeHmac(payloadPart.getBytes(StandardCharsets.US_ASCII));
        return BASE64_URL_ENC.encodeToString(sig);
    }

    private byte[] computeHmac(byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(cursorProperties.signingKey());
            return mac.doFinal(data);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 cursor signature", ex);
        }
    }

    private static String requireString(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || !node.isString() || node.asString().isBlank()) {
            throw new BadRequestException("INVALID_CURSOR", "Cursor missing or invalid field: " + field);
        }
        return node.asString();
    }

    public record CursorPayload(
            String ep,
            String sort,
            String dir,
            String mode,
            Boolean fuzzy,
            String qh,
            List<Object> k
    ) {
    }

    public record DecodedCursor(
            int version,
            String ep,
            long exp,
            String sort,
            String dir,
            String mode,
            Boolean fuzzy,
            String qh,
            JsonNode k
    ) {
    }
}
