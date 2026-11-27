package com.shiyu.ai.runtimeconsole.config;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Map;

import org.junit.jupiter.api.Test;

/** 覆盖控制台密钥属性源的按需解密行为。 */
class ConsoleSecretsPropertySourceTest {

    @Test
    void decryptsLazilyOnlyForRequestedKeys() {
        CountingProtector protector = new CountingProtector();
        ConsoleSecretsPropertySource source = new ConsoleSecretsPropertySource(
                Map.of("shiyu.ai.openai.api-key", "enc:sk-test"), protector);

        assertArrayEquals(new String[] {"shiyu.ai.openai.api-key"}, source.getPropertyNames());
        assertEquals(0, protector.unprotectCalls, "listing keys must not decrypt anything");

        assertEquals("sk-test", source.getProperty("shiyu.ai.openai.api-key"));
        assertEquals(1, protector.unprotectCalls);
        assertEquals("sk-test", source.getProperty("shiyu.ai.openai.api-key"));
        assertEquals(2, protector.unprotectCalls, "plaintext is decrypted on demand, never cached");
        assertNull(source.getProperty("shiyu.ai.openai.other-key"));
        assertEquals(2, protector.unprotectCalls, "unknown keys must not trigger decryption");
    }

    /** 只计数解密调用的桩保护器。 */
    private static final class CountingProtector implements ConfigSecretProtector {
        private int unprotectCalls;

        @Override
        public String protect(String plaintext) {
            return "enc:" + plaintext;
        }

        @Override
        public String unprotect(String ciphertext) {
            unprotectCalls++;
            return ciphertext.substring("enc:".length());
        }
    }
}
