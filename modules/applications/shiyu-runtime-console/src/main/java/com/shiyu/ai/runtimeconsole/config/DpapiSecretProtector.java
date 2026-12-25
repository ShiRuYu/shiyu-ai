package com.shiyu.ai.runtimeconsole.config;

import com.shiyu.ai.common.foundation.exception.BaseBizException;

import com.sun.jna.platform.win32.Crypt32Util;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;

/** 使用 Windows 当前用户 DPAPI 保护密钥，故意不提供明文回退。 */
public final class DpapiSecretProtector implements ConfigSecretProtector {

    private static final String PREFIX = "dpapi-current-user:";

    @Override
    public String protect(String plaintext) {
        requireWindows();
        if (plaintext == null) {
            throw new IllegalArgumentException("Secret value must not be null");
        }
        try {
            byte[] protectedBytes = Crypt32Util.cryptProtectData(plaintext.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(protectedBytes);
        } catch (RuntimeException exception) {
            throw new SecretProtectionException("Windows DPAPI could not protect the configuration secret", exception);
        }
    }

    @Override
    public String unprotect(String ciphertext) {
        requireWindows();
        if (ciphertext == null || !ciphertext.startsWith(PREFIX)) {
            throw new SecretProtectionException("Configuration secret is not a DPAPI CurrentUser value");
        }
        try {
            byte[] protectedBytes = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
            byte[] plaintext = Crypt32Util.cryptUnprotectData(protectedBytes);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (RuntimeException exception) {
            throw new SecretProtectionException(
                    "Windows DPAPI could not decrypt this secret for the current Windows user", exception);
        }
    }

    private static void requireWindows() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
            throw new SecretProtectionException("Protected startup secrets require Windows DPAPI; plaintext fallback is disabled");
        }
    }

    /**
     * 表示配置密钥加解密失败。整型码取 500 保持逃逸映射不变：控制台控制器
     * 捕获时映射 500 并回显消息，逃逸到全局处理器时 5xx 业务码只回通用文案，
     * 与收敛前落入兜底分支一致。
     */
    public static final class SecretProtectionException extends BaseBizException {
        private static final long serialVersionUID = 1L;

        public SecretProtectionException(String message) {
            super(message, 500);
        }

        public SecretProtectionException(String message, Throwable cause) {
            super(message, 500, cause);
        }
    }
}
