package com.shiyu.ai.common.foundation.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.util.UUID;

/** 验证 Ids 两种格式与原手写 UUID 写法等价：带连字符 36 字符、去连字符 32 位十六进制。 */
class IdsTest {

    @Test
    void hyphenatedIsStandardUuid() {
        String id = Ids.hyphenated();
        assertThat(id).hasSize(36);
        assertThat(UUID.fromString(id).toString()).isEqualTo(id);
    }

    @Test
    void compactHasNoHyphens() {
        String id = Ids.compact();
        assertThat(id).hasSize(32).matches("[0-9a-f]{32}");
    }

    @Test
    void prefixedKeepsPrefixAndHyphenatedUuid() {
        String id = Ids.prefixed("captcha_");
        assertThat(id).startsWith("captcha_").hasSize("captcha_".length() + 36);
        assertThat(UUID.fromString(id.substring("captcha_".length()))).isNotNull();
    }

    @Test
    void idsAreUnique() {
        assertThat(Ids.hyphenated()).isNotEqualTo(Ids.hyphenated());
        assertThat(Ids.compact()).isNotEqualTo(Ids.compact());
    }
}
