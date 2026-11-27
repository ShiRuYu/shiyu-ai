package com.shiyu.ai.runtimeconsole.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.runtimeconsole.config.DpapiSecretProtector.SecretProtectionException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 覆盖非 Windows 平台本地密钥保护器的加解密与密钥文件行为。 */
class LocalKeySecretProtectorTest {

    @TempDir Path appHome;

    private Path configDirectory() {
        return ConfigSnapshotStore.configDirectory(appHome);
    }

    @Test
    void roundTripsSecrets() {
        LocalKeySecretProtector protector = new LocalKeySecretProtector(configDirectory());

        String ciphertext = protector.protect("sk-test-secret");
        assertTrue(ciphertext.startsWith(LocalKeySecretProtector.PREFIX));
        assertEquals("sk-test-secret", protector.unprotect(ciphertext));
    }

    @Test
    void samePlaintextProducesDifferentCiphertext() {
        LocalKeySecretProtector protector = new LocalKeySecretProtector(configDirectory());

        assertNotEquals(protector.protect("same-value"), protector.protect("same-value"));
    }

    @Test
    void keyFilePersistsAcrossInstances() throws Exception {
        LocalKeySecretProtector first = new LocalKeySecretProtector(configDirectory());
        String ciphertext = first.protect("persisted-secret");

        LocalKeySecretProtector second = new LocalKeySecretProtector(configDirectory());
        assertEquals("persisted-secret", second.unprotect(ciphertext));
        assertEquals(1, countKeyFiles(), "the key file must be created once and reused");
    }

    @Test
    void keyFileIsRestrictedToOwnerOnly() throws Exception {
        new LocalKeySecretProtector(configDirectory());
        Path keyFile = configDirectory().resolve("secret-key.bin");
        assertTrue(Files.isRegularFile(keyFile));
        try {
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(keyFile);
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE), permissions);
        } catch (UnsupportedOperationException ignored) {
            // 非 POSIX 文件系统无法验证权限位，跳过本断言。
        }
    }

    @Test
    void tamperedCiphertextIsRejected() {
        LocalKeySecretProtector protector = new LocalKeySecretProtector(configDirectory());
        String ciphertext = protector.protect("tamper-me");
        String tampered = ciphertext.substring(0, ciphertext.length() - 2) + "AA";

        assertThrows(SecretProtectionException.class, () -> protector.unprotect(tampered));
    }

    @Test
    void dpapiCiphertextIsRejectedWithClearMessage() {
        LocalKeySecretProtector protector = new LocalKeySecretProtector(configDirectory());

        SecretProtectionException failure = assertThrows(
                SecretProtectionException.class,
                () -> protector.unprotect("dpapi-current-user:AAAA"));
        assertTrue(failure.getMessage().contains("DPAPI"));
    }

    @Test
    void nullPlaintextIsRejected() {
        LocalKeySecretProtector protector = new LocalKeySecretProtector(configDirectory());
        assertThrows(IllegalArgumentException.class, () -> protector.protect(null));
        assertThrows(SecretProtectionException.class, () -> protector.unprotect(null));
        assertThrows(SecretProtectionException.class, () -> protector.unprotect("not-a-protected-value"));
    }

    private long countKeyFiles() throws Exception {
        try (var files = Files.list(configDirectory())) {
            return files.filter(path -> path.getFileName().toString().equals("secret-key.bin")).count();
        }
    }
}
