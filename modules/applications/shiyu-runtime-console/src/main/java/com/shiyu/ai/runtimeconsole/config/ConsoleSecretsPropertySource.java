package com.shiyu.ai.runtimeconsole.config;

import java.util.Map;

import org.springframework.core.env.EnumerablePropertySource;

/**
 * 控制台持久化密钥的属性源：只保存密文，Spring 解析属性时才按需解密一次，
 * 解出的明文不写入系统属性、不进入环境变量快照，也不在任何全局 Map 里缓存。
 * 解密失败时直接抛错（fail-closed），启动不会用空值或旧值悄悄继续。
 */
public final class ConsoleSecretsPropertySource extends EnumerablePropertySource<Map<String, String>> {

    public static final String NAME = "consoleSecrets";

    private final ConfigSecretProtector secretProtector;

    public ConsoleSecretsPropertySource(Map<String, String> encryptedSecrets, ConfigSecretProtector secretProtector) {
        super(NAME, encryptedSecrets == null ? Map.of() : Map.copyOf(encryptedSecrets));
        if (secretProtector == null) {
            throw new IllegalArgumentException("Secret protector must not be null");
        }
        this.secretProtector = secretProtector;
    }

    @Override
    public String[] getPropertyNames() {
        return getSource().keySet().toArray(String[]::new);
    }

    @Override
    public Object getProperty(String name) {
        String ciphertext = getSource().get(name);
        if (ciphertext == null) {
            return null;
        }
        return secretProtector.unprotect(ciphertext);
    }
}
