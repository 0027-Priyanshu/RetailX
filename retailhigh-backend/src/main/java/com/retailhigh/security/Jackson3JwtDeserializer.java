package com.retailhigh.security;

import io.jsonwebtoken.io.AbstractDeserializer;
import tools.jackson.databind.json.JsonMapper;

import java.io.Reader;
import java.util.Map;
import java.util.Objects;

public class Jackson3JwtDeserializer extends AbstractDeserializer<Map<String, ?>> {

    private final JsonMapper jsonMapper;

    public Jackson3JwtDeserializer(JsonMapper jsonMapper) {
        this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper must not be null");
    }

    @Override
    @SuppressWarnings("unchecked")
    protected Map<String, ?> doDeserialize(Reader reader) {
        return jsonMapper.readValue(reader, Map.class);
    }
}
