package com.shiyu.ai.common.foundation.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * 验证字符串工具的常用分支。
 */
class StringUtilsTest {

    @Test
    void isEmptyOnlyTreatsNullAndEmptyAsEmpty() {
        assertThat(StringUtils.isEmpty(null)).isTrue();
        assertThat(StringUtils.isEmpty("")).isTrue();
        assertThat(StringUtils.isEmpty(" ")).isFalse();
        assertThat(StringUtils.isEmpty("a")).isFalse();
        assertThat(StringUtils.isNotEmpty("a")).isTrue();
        assertThat(StringUtils.isNotEmpty("")).isFalse();
    }

    @Test
    void trimAndBlankToDefault() {
        assertThat(StringUtils.trim("  a  ")).isEqualTo("a");
        assertThat(StringUtils.trim(null)).isNull();
        assertThat(StringUtils.blankToDefault(null, "d")).isEqualTo("d");
        assertThat(StringUtils.blankToDefault("  ", "d")).isEqualTo("d");
        assertThat(StringUtils.blankToDefault("x", "d")).isEqualTo("x");
    }

    @Test
    void substring() {
        assertThat(StringUtils.substring("hello", 1)).isEqualTo("ello");
        assertThat(StringUtils.substring("hello", 1, 3)).isEqualTo("el");
    }

    @Test
    void formatAndIsHttp() {
        assertThat(StringUtils.format("Hello {}", "World")).isEqualTo("Hello World");
        assertThat(StringUtils.isHttp("https://example.com")).isTrue();
        assertThat(StringUtils.isHttp("http://example.com/a?b=1")).isTrue();
        assertThat(StringUtils.isHttp("notaurl")).isFalse();
    }

    @Test
    void str2SetAndStr2List() {
        assertThat(StringUtils.str2Set("a,b,a", ",")).containsExactlyInAnyOrder("a", "b");
        assertThat(StringUtils.str2List("a, b ,c", ",", false, true))
                .containsExactly("a", "b", "c");
        assertThat(StringUtils.str2List("a,,b", ",", true, false)).containsExactly("a", "b");
        assertThat(StringUtils.str2List("", ",", true, false)).isEmpty();
        assertThat(StringUtils.str2List(null, ",", true, false)).isEmpty();
    }

    @Test
    void caseConversions() {
        assertThat(StringUtils.toUnderScoreCase("userName")).isEqualTo("user_name");
        assertThat(StringUtils.toCamelCase("user_name")).isEqualTo("userName");
        assertThat(StringUtils.convertToCamelCase("HELLO_WORLD")).isEqualTo("HelloWorld");
    }

    @Test
    void padl() {
        assertThat(StringUtils.padl(5, 3)).isEqualTo("005");
        assertThat(StringUtils.padl(12345, 3)).isEqualTo("345");
        assertThat(StringUtils.padl("ab", 4, '0')).isEqualTo("00ab");
        assertThat(StringUtils.padl((String) null, 2, '0')).isEqualTo("00");
    }

    @Test
    void splitList() {
        assertThat(StringUtils.splitList("a,b,c")).containsExactly("a", "b", "c");
        assertThat(StringUtils.splitList("a;b;c", ";")).containsExactly("a", "b", "c");
        assertThat(StringUtils.splitList("")).isEmpty();
        assertThat(StringUtils.splitList(null)).isEmpty();
    }

    @Test
    void antPathMatching() {
        assertThat(StringUtils.isMatch("/api/**", "/api/users")).isTrue();
        assertThat(StringUtils.isMatch("/api/*", "/api/a/b")).isFalse();
        assertThat(StringUtils.isMatch("/api/*", "/api/a")).isTrue();
        assertThat(StringUtils.matches("/api/users", java.util.List.of("/api/**"))).isTrue();
        assertThat(StringUtils.matches("/other", java.util.List.of("/api/**"))).isFalse();
    }

    @Test
    void ignoreCaseComparisons() {
        assertThat(StringUtils.inStringIgnoreCase("ABC", "abc", "def")).isTrue();
        assertThat(StringUtils.inStringIgnoreCase("xyz", "abc", "def")).isFalse();
        assertThat(StringUtils.containsAnyIgnoreCase("hello world", "WORLD")).isTrue();
        assertThat(StringUtils.containsAnyIgnoreCase("hello", "xyz")).isFalse();
        assertThat(StringUtils.equalsAnyIgnoreCase("Abc", "abc", "def")).isTrue();
    }
}
