package com.retailhigh.common;

import com.retailhigh.common.CursorCodec.CursorPayload;
import com.retailhigh.common.CursorCodec.DecodedCursor;
import com.retailhigh.config.CursorProperties;
import com.retailhigh.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CursorCodecTest {

    private static final String TEST_SECRET = "mN4pQ8rS2tU6vW0xY3zA5bC7dE9fG1hJ3kL5mN7pQ9r=";
    private final Clock fixedClock = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final CursorCodec codec = new CursorCodec(new CursorProperties(TEST_SECRET, 3600L), jsonMapper, fixedClock);

    @Test
    void encodesDecodesAndDetectsTamperingAndExpiration() {
        UUID id = UUID.fromString("01938a4f-1c20-7000-8000-00000000012a");
        String qh = CursorCodec.canonicalHash(Map.of("ep", "products_search", "q_canonical", "atta", "mode", "fts"));

        String token = codec.encode(new CursorPayload(
                CursorCodec.EP_PRODUCTS_SEARCH,
                "relevance",
                "desc",
                "fts",
                false,
                qh,
                List.of(new BigDecimal("0.625000"), id)
        ));

        DecodedCursor decoded = codec.decodeAndVerify(
                token,
                CursorCodec.EP_PRODUCTS_SEARCH,
                "relevance",
                "desc",
                qh,
                "auto",
                false
        );
        assertThat(decoded.mode()).isEqualTo("fts");
        assertThat(CursorCodec.readBigDecimal(decoded.k().get(0))).isEqualByComparingTo("0.625000");
        assertThat(CursorCodec.readUuid(decoded.k().get(1))).isEqualTo(id);

        // Tamper signature
        String tamperedSig = token.substring(0, token.length() - 1) + (token.endsWith("A") ? "B" : "A");
        assertThatThrownBy(() -> codec.decodeAndVerify(
                tamperedSig, CursorCodec.EP_PRODUCTS_SEARCH, "relevance", "desc", qh, "auto", false))
                .isInstanceOf(BadRequestException.class)
                .extracting("errorCode")
                .isEqualTo("INVALID_CURSOR");

        // Malformed token
        assertThatThrownBy(() -> codec.decodeAndVerify(
                "not-a-valid-cursor", CursorCodec.EP_PRODUCTS_SEARCH, "relevance", "desc", qh, "auto", false))
                .isInstanceOf(BadRequestException.class)
                .extracting("errorCode")
                .isEqualTo("INVALID_CURSOR");

        // Expired token
        String expired = codec.encodeWithExpiration(
                new CursorPayload(CursorCodec.EP_PRODUCTS_SEARCH, "relevance", "desc", "fts", false, qh, List.of(1, id)),
                fixedClock.instant().getEpochSecond() - 1
        );
        assertThatThrownBy(() -> codec.decodeAndVerify(
                expired, CursorCodec.EP_PRODUCTS_SEARCH, "relevance", "desc", qh, "auto", false))
                .isInstanceOf(BadRequestException.class)
                .extracting("errorCode")
                .isEqualTo("EXPIRED_CURSOR");
    }

    @Test
    void enforcesVersionEndpointModeFuzzyDirAndCanonicalQueryHash() {
        UUID id = UUID.fromString("01938a4f-1c20-7000-8000-00000000012a");
        String qh = CursorCodec.canonicalHash(Map.of("ep", "products_search", "q_canonical", "atta", "mode", "fts", "dir", "asc"));

        String token = codec.encode(new CursorPayload(
                CursorCodec.EP_PRODUCTS_SEARCH,
                "price_asc",
                "asc",
                "fts",
                false,
                qh,
                List.of(14900, id)
        ));

        // Cross-endpoint replay -> CURSOR_QUERY_MISMATCH
        assertThatThrownBy(() -> codec.decodeAndVerify(
                token, CursorCodec.EP_INVENTORY_LIST, "id_asc", "asc", qh, null, null))
                .isInstanceOf(BadRequestException.class)
                .extracting("errorCode")
                .isEqualTo("CURSOR_QUERY_MISMATCH");

        // Explicit mode mismatch -> CURSOR_QUERY_MISMATCH
        assertThatThrownBy(() -> codec.decodeAndVerify(
                token, CursorCodec.EP_PRODUCTS_SEARCH, "price_asc", "asc", qh, "fuzzy", false))
                .isInstanceOf(BadRequestException.class)
                .extracting("errorCode")
                .isEqualTo("CURSOR_QUERY_MISMATCH");

        // Fuzzy mismatch -> CURSOR_QUERY_MISMATCH
        assertThatThrownBy(() -> codec.decodeAndVerify(
                token, CursorCodec.EP_PRODUCTS_SEARCH, "price_asc", "asc", qh, "auto", true))
                .isInstanceOf(BadRequestException.class)
                .extracting("errorCode")
                .isEqualTo("CURSOR_QUERY_MISMATCH");

        // Direction mismatch -> CURSOR_QUERY_MISMATCH
        assertThatThrownBy(() -> codec.decodeAndVerify(
                token, CursorCodec.EP_PRODUCTS_SEARCH, "price_asc", "desc", qh, "auto", false))
                .isInstanceOf(BadRequestException.class)
                .extracting("errorCode")
                .isEqualTo("CURSOR_QUERY_MISMATCH");

        // Filter qh mismatch -> CURSOR_QUERY_MISMATCH
        String otherQh = CursorCodec.canonicalHash(Map.of("ep", "products_search", "q_canonical", "dal", "mode", "fts", "dir", "asc"));
        assertThatThrownBy(() -> codec.decodeAndVerify(
                token, CursorCodec.EP_PRODUCTS_SEARCH, "price_asc", "asc", otherQh, "auto", false))
                .isInstanceOf(BadRequestException.class)
                .extracting("errorCode")
                .isEqualTo("CURSOR_QUERY_MISMATCH");
    }

    @Test
    void rejectsUnsupportedVersionAndChecksCanonicalHashLengthPrefixing() throws Exception {
        // Forge valid HMAC with v=2 to verify UNSUPPORTED_CURSOR_VERSION check
        String json = "{\"v\":2,\"ep\":\"inventory_list\",\"exp\":1796299600,\"sort\":\"id_asc\",\"dir\":\"asc\",\"qh\":\"abc\",\"k\":[]}";
        String payloadPart = Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        CursorProperties props = new CursorProperties(TEST_SECRET, 3600L);
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(props.signingKey());
        String sigPart = Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(payloadPart.getBytes(StandardCharsets.US_ASCII)));

        assertThatThrownBy(() -> codec.decodeAndVerifyEnvelope(payloadPart + "." + sigPart, CursorCodec.EP_INVENTORY_LIST))
                .isInstanceOf(BadRequestException.class)
                .extracting("errorCode")
                .isEqualTo("UNSUPPORTED_CURSOR_VERSION");

        Map<String, String> m1 = new LinkedHashMap<>();
        m1.put("a", "12");
        m1.put("b", "3");
        Map<String, String> m2 = new LinkedHashMap<>();
        m2.put("a", "1");
        m2.put("b", "23");
        assertThat(CursorCodec.canonicalHash(m1)).isNotEqualTo(CursorCodec.canonicalHash(m2));
    }

    @Test
    void rejectsWhitespaceAndDegenerateCursorSecrets() {
        assertThatThrownBy(() -> new CursorProperties(" " + TEST_SECRET, 3600L))
                .isInstanceOf(IllegalStateException.class);
        String allZeros = Base64.getEncoder().encodeToString(new byte[32]);
        assertThatThrownBy(() -> new CursorProperties(allZeros, 3600L))
                .isInstanceOf(IllegalStateException.class);
    }
}
