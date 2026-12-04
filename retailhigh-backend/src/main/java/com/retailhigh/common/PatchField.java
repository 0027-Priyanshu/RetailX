package com.retailhigh.common;

import java.util.Objects;

public sealed interface PatchField<T>
        permits PatchField.Omitted, PatchField.Null, PatchField.Value {

    @SuppressWarnings("unchecked")
    static <T> PatchField<T> omitted() {
        return (PatchField<T>) Omitted.INSTANCE;
    }

    @SuppressWarnings("unchecked")
    static <T> PatchField<T> nullValue() {
        return (PatchField<T>) Null.INSTANCE;
    }

    static <T> PatchField<T> of(T value) {
        if (value == null) {
            return nullValue();
        }
        return new Value<>(value);
    }

    static <T> PatchField<T> orOmitted(PatchField<T> field) {
        return field == null ? omitted() : field;
    }

    default boolean isPresent() {
        return !(this instanceof Omitted<T>);
    }

    default boolean isNull() {
        return this instanceof Null<T>;
    }

    default boolean isValue() {
        return this instanceof Value<T>;
    }

    final class Omitted<T> implements PatchField<T> {
        private static final Omitted<?> INSTANCE = new Omitted<>();

        private Omitted() {
        }

        @Override
        public String toString() {
            return "PatchField.Omitted";
        }
    }

    final class Null<T> implements PatchField<T> {
        private static final Null<?> INSTANCE = new Null<>();

        private Null() {
        }

        @Override
        public String toString() {
            return "PatchField.Null";
        }
    }

    record Value<T>(T value) implements PatchField<T> {
        public Value {
            Objects.requireNonNull(value, "PatchField.Value requires non-null value");
        }
    }
}
