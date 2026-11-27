package com.shiyu.ai.common.foundation.utils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * 验证密码工具的编码、校验与随机密码生成。
 */
class PasswordUtilsTest {

    @Test
    void encodeProducesBcryptHashThatMatches() {
        String encoded = PasswordUtils.encode("secret123");

        assertThat(encoded).startsWith("$2a$");
        assertThat(encoded).isNotEqualTo("secret123");
        assertThat(PasswordUtils.matches("secret123", encoded)).isTrue();
        assertThat(PasswordUtils.matches("wrong-password", encoded)).isFalse();
    }

    @Test
    void encodeIsSalted() {
        assertThat(PasswordUtils.encode("same-password"))
                .isNotEqualTo(PasswordUtils.encode("same-password"));
    }

    @Test
    void encodeRejectsNullOrEmpty() {
        assertThatThrownBy(() -> PasswordUtils.encode(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PasswordUtils.encode(""))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void matchesReturnsFalseForNullInput() {
        String encoded = PasswordUtils.encode("secret123");

        assertThat(PasswordUtils.matches(null, encoded)).isFalse();
        assertThat(PasswordUtils.matches("secret123", null)).isFalse();
        assertThat(PasswordUtils.matches(null, null)).isFalse();
    }

    @Test
    void generateRandomPasswordIsTwelveCharsAndUnique() {
        String first = PasswordUtils.generateRandomPassword();
        String second = PasswordUtils.generateRandomPassword();

        assertThat(first).hasSize(12);
        assertThat(second).hasSize(12);
        assertThat(first).isNotEqualTo(second);
        assertThat(PasswordUtils.generateDefaultPassword()).hasSize(12);
    }

    @Test
    void upgradeEncodingFlagsNullAndEmpty() {
        assertThat(PasswordUtils.upgradeEncoding(null)).isTrue();
        assertThat(PasswordUtils.upgradeEncoding("")).isTrue();
        assertThat(PasswordUtils.upgradeEncoding(PasswordUtils.encode("secret123"))).isFalse();
    }
}
