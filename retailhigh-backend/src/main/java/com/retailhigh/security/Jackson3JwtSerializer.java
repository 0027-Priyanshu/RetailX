package com.retailhigh.security;

import io.jsonwebtoken.io.AbstractSerializer;
import tools.jackson.databind.json.JsonMapper;

import java.io.OutputStream;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public class Jackson3JwtSerializer extends AbstractSerializer<Map<String, ?>> {

    private final JsonMapper jsonMapper;

    public Jackson3JwtSerializer(JsonMapper jsonMapper) {
        this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper must not be null");
    }

    @Override
    protected void doSerialize(Map<String, ?> value, OutputStream out) {
        Map<String, Object> normalized = new LinkedHashMap<>(value.size());
        for (Map.Entry<String, ?> entry : value.entrySet()) {
            Object v = entry.getValue();
            if (v instanceof Date date) {
                normalized.put(entry.getKey(), date.toInstant().getEpochSecond());
            } else if (v instanceof Instant instant) {
                normalized.put(entry.getKey(), instant.getEpochSecond());
            } else {
                normalized.put(entry.getKey(), v);
            }
        }
        jsonMapper.writeValue(out, normalized);
    }
}
