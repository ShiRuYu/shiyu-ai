package com.shiyu.ai.iam.implementation.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 验证统一密码强度校验的规则与错误信息。 */
class PasswordStrengthValidatorTest {

    @Test
    void rejectsTooShortLetterOnlyAndDigitOnlyPasswords() {
        // 空、太短、纯字母、纯数字都不达标。
        assertFalse(PasswordStrengthValidator.isStrong(null));
        assertFalse(PasswordStrengthValidator.isStrong(""));
        assertFalse(PasswordStrengthValidator.isStrong("Ab12345"));
        assertFalse(PasswordStrengthValidator.isStrong("abcdefgh"));
        assertFalse(PasswordStrengthValidator.isStrong("12345678"));
        assertFalse(PasswordStrengthValidator.isStrong("password"));
    }

    @Test
    void acceptsPasswordsWithLettersAndDigitsOfEnoughLength() {
        assertTrue(PasswordStrengthValidator.isStrong("abcd1234"));
        assertTrue(PasswordStrengthValidator.isStrong("Secret123"));
        assertTrue(PasswordStrengthValidator.isStrong("p@ssw0rd!2026"));
    }

    @Test
    void validateThrowsWithSpecificRequirementMessage() {
        IllegalArgumentException thrown =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> PasswordStrengthValidator.validate("weak"));
        // 错误信息直接说明规则，不只说“密码不符合要求”。
        assertEquals("密码长度至少 8 位，且必须同时包含字母和数字", thrown.getMessage());
        assertEquals(
                PasswordStrengthValidator.REQUIREMENT_MESSAGE, thrown.getMessage());
        PasswordStrengthValidator.validate("Strong123");
    }
}
