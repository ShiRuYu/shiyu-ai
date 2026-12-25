package com.shiyu.ai.common.foundation.utils;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;

/** 验证 SHA-256 唯一口径的 hex、Base64URL、分段与常量时间比较。 */
class HashUtilsTest {

    /** "abc" 的 SHA-256 已知向量。 */
    private static final String ABC_HEX =
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @Test
    void sha256HexMatchesKnownVector() {
        assertThat(HashUtils.sha256Hex("abc")).isEqualTo(ABC_HEX);
        assertThat(HashUtils.sha256Hex("abc".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(ABC_HEX);
        assertThat(HexFormat.of().formatHex(HashUtils.sha256("abc".getBytes(StandardCharsets.UTF_8))))
                .isEqualTo(ABC_HEX);
    }

    @Test
    void sha256HexOfPartsEqualsConcatenation() {
        byte[] key = "key".getBytes(StandardCharsets.UTF_8);
        byte[] code = "123456".getBytes(StandardCharsets.UTF_8);

        assertThat(HashUtils.sha256Hex(key, code)).isEqualTo(HashUtils.sha256Hex("key123456"));
    }

    @Test
    void sha256Base64UrlIsUnpaddedUrlEncodingOfDigest() {
        String encoded = HashUtils.sha256Base64Url("abc");

        assertThat(encoded).doesNotContain("=", "+", "/");
        assertThat(Base64.getUrlDecoder().decode(encoded))
                .isEqualTo(HexFormat.of().parseHex(ABC_HEX));
        assertThat(HashUtils.sha256Base64Url("abc".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(encoded);
    }

    @Test
    void newDigestSupportsFramedUpdates() {
        var digest = HashUtils.newSha256Digest();
        digest.update("ab".getBytes(StandardCharsets.UTF_8));
        digest.update("c".getBytes(StandardCharsets.UTF_8));

        assertThat(HexFormat.of().formatHex(digest.digest())).isEqualTo(ABC_HEX);
    }

    @Test
    void constantTimeEqualsHandlesNullAndMismatch() {
        assertThat(HashUtils.constantTimeEquals("token", "token")).isTrue();
        assertThat(HashUtils.constantTimeEquals("token", "tokem")).isFalse();
        assertThat(HashUtils.constantTimeEquals("token", null)).isFalse();
        assertThat(HashUtils.constantTimeEquals(null, "token")).isFalse();
        assertThat(HashUtils.constantTimeEquals(new byte[] {1, 2}, new byte[] {1, 2})).isTrue();
        assertThat(HashUtils.constantTimeEquals(new byte[] {1, 2}, null)).isFalse();
    }
}
