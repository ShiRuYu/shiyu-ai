package com.shiyu.ai.tooling.implementation.plugin.security;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.util.Base64;

/**
 * 验证插件签名校验：Ed25519 验签与篡改检出、可信发布者按指纹或精确公钥匹配。
 */
class PluginSignatureVerifierTest {
    @Test
    void verifiesEd25519AndDetectsTampering() throws Exception {
        var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        String manifest = "{\"id\":\"demo\",\"version\":\"1\"}";
        var signer = java.security.Signature.getInstance("Ed25519");
        signer.initSign(pair.getPrivate());
        signer.update(manifest.getBytes(StandardCharsets.UTF_8));
        String signature = Base64.getEncoder().encodeToString(signer.sign());
        String key = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
        assertTrue(PluginSignatureVerifier.verify(manifest, signature, key));
        assertFalse(PluginSignatureVerifier.verify(manifest + "!", signature, key));
        assertEquals(64, PluginSignatureVerifier.sha256(manifest).length());
        assertEquals(64, PluginSignatureVerifier.fingerprint(key).length());
    }

    @Test
    void trustedPublisherMatchesFingerprintOrExactKey() throws Exception {
        var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        String key = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
        assertTrue(
                new TrustedPublisherRegistry(PluginSignatureVerifier.fingerprint(key))
                        .isTrusted(key));
        assertTrue(new TrustedPublisherRegistry(key).isTrusted(key));
        assertFalse(new TrustedPublisherRegistry("").isTrusted(key));
    }
}
