package com.shiyu.ai.runtimeconsole.config;

import com.shiyu.ai.common.foundation.security.AesGcmCipher;
import com.shiyu.ai.runtimeconsole.config.DpapiSecretProtector.SecretProtectionException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Set;

/**
 * 非 Windows 平台的配置密钥保护器：AES-256-GCM 加密，密钥为随机生成的 256 位密钥，
 * 以仅属主可读写的权限保存在配置目录下的密钥文件中。
 *
 * <p>安全边界与 Windows DPAPI 当前用户模式相当：同一操作系统用户能读到密钥文件就能解密，
 * 不是硬件级保护。密钥文件本身不提供明文回退；密钥文件丢失或损坏后，已保存的密钥无法恢复，
 * 需要在控制台重新录入。</p>
 *
 * <p>字节级 AES-GCM 委托 foundation {@link AesGcmCipher}（本模块已直接依赖
 * foundation，且本类运行在主应用进程而非独立 launcher 进程）；存量格式不变：
 * {@code local-key-v1:} 前缀 + 标准 Base64({@code iv || ciphertext||tag})，无 AAD。
 */
public final class LocalKeySecretProtector implements ConfigSecretProtector {

    static final String PREFIX = "local-key-v1:";
    private static final String KEY_FILE_NAME = "secret-key.bin";
    private static final int KEY_BYTES = 32;

    private final Path keyFile;
    private final AesGcmCipher cipher;

    /** 加载或首次生成保存在给定配置目录下的本地密钥。 */
    public LocalKeySecretProtector(Path configDirectory) {
        if (configDirectory == null) {
            throw new IllegalArgumentException("Config directory must not be null");
        }
        this.keyFile = configDirectory.toAbsolutePath().normalize().resolve(KEY_FILE_NAME);
        byte[] key = loadOrCreateKey(keyFile);
        try {
            this.cipher = new AesGcmCipher(key);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    @Override
    public String protect(String plaintext) {
        if (plaintext == null) {
            throw new IllegalArgumentException("Secret value must not be null");
        }
        try {
            byte[] combined = cipher.encrypt(plaintext.getBytes(StandardCharsets.UTF_8), null);
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (GeneralSecurityException exception) {
            throw new SecretProtectionException("Local key protector could not protect the configuration secret", exception);
        }
    }

    @Override
    public String unprotect(String ciphertext) {
        if (ciphertext == null || !ciphertext.startsWith(PREFIX)) {
            throw new SecretProtectionException(
                    "Configuration secret is not a local-key value; secrets protected with Windows DPAPI cannot be decrypted on this platform");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
            if (combined.length <= AesGcmCipher.NONCE_BYTES) {
                throw new SecretProtectionException("Configuration secret is not a valid local-key value");
            }
            byte[] plaintext = cipher.decrypt(combined, null);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (SecretProtectionException exception) {
            throw exception;
        } catch (IllegalArgumentException | GeneralSecurityException exception) {
            throw new SecretProtectionException("Local key protector could not decrypt this configuration secret", exception);
        }
    }

    private static byte[] loadOrCreateKey(Path keyFile) {
        try {
            Files.createDirectories(keyFile.getParent());
            if (Files.isRegularFile(keyFile)) {
                byte[] existing = Files.readAllBytes(keyFile);
                if (existing.length != KEY_BYTES) {
                    throw new SecretProtectionException(
                            "Local secret key file has an unexpected length: " + keyFile);
                }
                return existing;
            }
            byte[] generated = new byte[KEY_BYTES];
            new SecureRandom().nextBytes(generated);
            Path temporary = Files.createTempFile(keyFile.getParent(), KEY_FILE_NAME, ".tmp");
            try {
                Files.write(temporary, generated, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
                restrictToOwnerOnly(temporary);
                try {
                    Files.move(temporary, keyFile, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary, keyFile, StandardCopyOption.REPLACE_EXISTING);
                }
                restrictToOwnerOnly(keyFile);
            } finally {
                Files.deleteIfExists(temporary);
            }
            return generated;
        } catch (IOException exception) {
            throw new SecretProtectionException("Cannot access the local secret key file: " + keyFile, exception);
        }
    }

    /** 仅在支持 POSIX 权限的文件系统上把密钥文件收紧为属主读写；不支持时保持默认权限。 */
    private static void restrictToOwnerOnly(Path file) {
        try {
            Set<PosixFilePermission> ownerOnly = EnumSet.of(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(file, ownerOnly);
        } catch (UnsupportedOperationException | IOException | SecurityException ignored) {
            // 非 POSIX 文件系统或权限不足时无法收紧，密钥文件仍可用；调用方应在部署时检查目录权限。
        }
    }
}
