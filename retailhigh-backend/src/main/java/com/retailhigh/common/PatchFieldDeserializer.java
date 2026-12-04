package com.retailhigh.common;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ValueDeserializer;

public class PatchFieldDeserializer extends ValueDeserializer<PatchField<?>> {

    private final JavaType valueType;

    public PatchFieldDeserializer() {
        this(null);
    }

    private PatchFieldDeserializer(JavaType valueType) {
        this.valueType = valueType;
    }

    @Override
    public ValueDeserializer<?> createContextual(DeserializationContext ctxt, BeanProperty property) {
        JavaType wrapperType = property != null ? property.getType() : ctxt.getContextualType();
        JavaType innerType = wrapperType != null && wrapperType.containedTypeCount() > 0
                ? wrapperType.containedType(0)
                : ctxt.constructType(Object.class);
        return new PatchFieldDeserializer(innerType);
    }

    @Override
    public PatchField<?> deserialize(JsonParser p, DeserializationContext ctxt) {
        JavaType targetType = valueType != null ? valueType : ctxt.constructType(Object.class);
        Object value = ctxt.readValue(p, targetType);
        return PatchField.of(value);
    }

    @Override
    public PatchField<?> getNullValue(DeserializationContext ctxt) {
        return PatchField.nullValue();
    }

    @Override
    public PatchField<?> getAbsentValue(DeserializationContext ctxt) {
        return PatchField.omitted();
    }
}
