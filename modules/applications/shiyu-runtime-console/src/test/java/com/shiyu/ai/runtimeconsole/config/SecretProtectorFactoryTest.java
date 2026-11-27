package com.shiyu.ai.runtimeconsole.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 覆盖按平台选择密钥保护器的工厂。 */
class SecretProtectorFactoryTest {

    @TempDir Path appHome;

    @Test
    void selectsLocalKeyProtectorOnNonWindows() {
        assertFalse(SecretProtectorFactory.isWindows(), "this sandbox runs on Linux");
        assertInstanceOf(
                LocalKeySecretProtector.class, SecretProtectorFactory.forPlatform(appHome));
    }

    @Test
    void rejectsNullAppHome() {
        assertThrows(IllegalArgumentException.class, () -> SecretProtectorFactory.forPlatform(null));
    }

    @Test
    void localKeyProtectorCanRoundTripViaFactory() {
        ConfigSecretProtector protector = SecretProtectorFactory.forPlatform(appHome);
        assertTrue(protector.unprotect(protector.protect("factory-secret")).equals("factory-secret"));
    }
}
