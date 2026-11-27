package com.shiyu.ai.tooling.implementation.plugin.lifecycle;

import com.shiyu.ai.tooling.implementation.plugin.security.PluginSignatureVerifier;
import com.shiyu.ai.tooling.implementation.plugin.security.TrustedPublisherRegistry;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Base64;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/**
 * 为目录加载验签测试构造签名插件 JAR 的辅助方法。
 *
 * <p>清单字段写入 {@code META-INF/MANIFEST.MF} 的 {@code Plugin-*} 主属性，
 * 签名即对 {@link PluginLoader#canonicalManifest(Map)} 规范文本的 Ed25519 签名，
 * 与生产加载路径共用同一格式。
 */
public final class TestPluginJars {

    private static final String PLUGIN_SERVICE =
            "META-INF/services/com.shiyu.ai.tooling.contract.plugin.spi.Plugin";

    private TestPluginJars() {}

    /** 生成一对 Ed25519 密钥。 */
    public static KeyPair newKeyPair() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    /** 公钥 Base64。 */
    public static String publicKeyBase64(KeyPair pair) {
        return Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
    }

    /** 对规范清单文本签名，返回 Base64 签名。 */
    public static String sign(String canonicalManifest, PrivateKey privateKey) throws Exception {
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(privateKey);
        signer.update(canonicalManifest.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(signer.sign());
    }

    /** 构造只信任给定密钥对的加载器。 */
    public static PluginLoader trustedLoader(KeyPair pair) {
        return new PluginLoader(new TrustedPublisherRegistry(publicKeyBase64(pair)));
    }

    /** 构造不信任任何发布者的加载器。 */
    public static PluginLoader untrustedLoader() {
        return new PluginLoader(new TrustedPublisherRegistry(""));
    }

    /** 写一个签名清单完整、发布者为给定密钥对的插件 JAR。 */
    public static Path writeSignedJar(
            Path dir,
            String fileName,
            Map<String, String> fields,
            KeyPair pair,
            String serviceImplClassName)
            throws Exception {
        String canonicalManifest = PluginLoader.canonicalManifest(fields);
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        for (Map.Entry<String, String> field : fields.entrySet()) {
            attributes.putValue("Plugin-" + capitalize(field.getKey()), field.getValue());
        }
        attributes.putValue(
                PluginLoader.SIGNATURE_ATTRIBUTE, sign(canonicalManifest, pair.getPrivate()));
        attributes.putValue(PluginLoader.PUBLISHER_KEY_ATTRIBUTE, publicKeyBase64(pair));
        return writeJar(dir, fileName, manifest, serviceImplClassName);
    }

    /** 写一个签名清单被篡改的插件 JAR：签名是对另一份字段算出的，加载时应校验失败。 */
    public static Path writeTamperedJar(
            Path dir,
            String fileName,
            Map<String, String> fields,
            Map<String, String> signedFields,
            KeyPair pair,
            String serviceImplClassName)
            throws Exception {
        String canonicalManifest = PluginLoader.canonicalManifest(signedFields);
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        for (Map.Entry<String, String> field : fields.entrySet()) {
            attributes.putValue("Plugin-" + capitalize(field.getKey()), field.getValue());
        }
        attributes.putValue(
                PluginLoader.SIGNATURE_ATTRIBUTE, sign(canonicalManifest, pair.getPrivate()));
        attributes.putValue(PluginLoader.PUBLISHER_KEY_ATTRIBUTE, publicKeyBase64(pair));
        return writeJar(dir, fileName, manifest, serviceImplClassName);
    }

    /** 写一个不带任何签名清单的插件 JAR。 */
    public static Path writeUnsignedJar(Path dir, String fileName, String serviceImplClassName)
            throws Exception {
        return writeJar(dir, fileName, new Manifest(), serviceImplClassName);
    }

    private static Path writeJar(
            Path dir, String fileName, Manifest manifest, String serviceImplClassName)
            throws Exception {
        Path jar = dir.resolve(fileName);
        try (JarOutputStream output =
                new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            if (serviceImplClassName != null) {
                output.putNextEntry(new JarEntry(PLUGIN_SERVICE));
                output.write(
                        (serviceImplClassName + "\n").getBytes(StandardCharsets.UTF_8));
                output.closeEntry();
            }
            output.flush();
        }
        return jar;
    }

    private static String capitalize(String key) {
        if (key == null || key.isEmpty()) return key;
        String[] parts = key.split("-");
        StringBuilder result = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (result.length() > 0) result.append('-');
            result.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) result.append(part.substring(1));
        }
        return result.toString();
    }

    /** 供指纹断言使用。 */
    public static String fingerprint(KeyPair pair) {
        return PluginSignatureVerifier.fingerprint(publicKeyBase64(pair));
    }
}
