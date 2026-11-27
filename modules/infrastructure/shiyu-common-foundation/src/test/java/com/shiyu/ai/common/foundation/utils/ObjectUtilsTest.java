package com.shiyu.ai.common.foundation.utils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * 验证对象工具的空值守卫与默认值分支。
 */
class ObjectUtilsTest {

    @Test
    void requireNonNullReturnsValueOrThrows() {
        assertThat(ObjectUtils.requireNonNull("x")).isEqualTo("x");
        assertThatThrownBy(() -> ObjectUtils.requireNonNull(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void notNullGetterAppliesFunctionOnlyForNonNull() {
        Integer length = ObjectUtils.notNullGetter("abc", String::length);
        Integer nullLength = ObjectUtils.notNullGetter(null, String::length);
        Integer nullFunc = ObjectUtils.notNullGetter("abc", null);

        assertThat(length).isEqualTo(3);
        assertThat(nullLength).isNull();
        assertThat(nullFunc).isNull();
    }

    @Test
    void notNullGetterWithDefaultFallsBack() {
        Integer length = ObjectUtils.notNullGetter("abc", String::length, 7);
        Integer fallback = ObjectUtils.notNullGetter(null, String::length, 7);

        assertThat(length).isEqualTo(3);
        assertThat(fallback).isEqualTo(7);
    }

    @Test
    void notNullReturnsValueOrDefault() {
        assertThat(ObjectUtils.notNull("x", "d")).isEqualTo("x");
        assertThat(ObjectUtils.notNull(null, "d")).isEqualTo("d");
    }

    @Test
    void isNullAndIsNotNull() {
        assertThat(ObjectUtils.isNull(null)).isTrue();
        assertThat(ObjectUtils.isNull("x")).isFalse();
        assertThat(ObjectUtils.isNotNull("x")).isTrue();
        assertThat(ObjectUtils.isNotNull(null)).isFalse();
    }
}
