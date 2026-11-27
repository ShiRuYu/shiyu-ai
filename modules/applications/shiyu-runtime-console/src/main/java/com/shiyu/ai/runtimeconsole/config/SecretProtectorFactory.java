package com.shiyu.ai.runtimeconsole.config;

import java.nio.file.Path;
import java.util.Locale;

/** 按运行平台选择配置密钥保护器：Windows 用 DPAPI，其余平台用本地密钥文件保护器。 */
public final class SecretProtectorFactory {

    private SecretProtectorFactory() {}

    /** 当前运行平台是否为 Windows（DPAPI 可用）。 */
    public static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    /**
     * 为给定应用运行目录选择密钥保护器。Windows 返回 {@link DpapiSecretProtector}，
     * 其他平台返回 {@link LocalKeySecretProtector}，非 Windows 平台不再直接不可用。
     * 两种保护器的密文前缀不同，互不兼容：在 Windows 上保存的密钥仍需在 Windows 上解密。
     */
    public static ConfigSecretProtector forPlatform(Path appHome) {
        if (appHome == null) {
            throw new IllegalArgumentException("appHome must not be null");
        }
        if (isWindows()) {
            return new DpapiSecretProtector();
        }
        return new LocalKeySecretProtector(ConfigSnapshotStore.configDirectory(appHome));
    }
}
