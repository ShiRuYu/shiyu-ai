package com.shiyu.ai.common.foundation.utils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

/**
 * 验证 JSON 工具的序列化、反序列化与片段提取。
 */
class JSONUtilsTest {

    @Test
    void toJsonStringReturnsNullForNull() {
        assertThat(JSONUtils.toJsonString(null)).isNull();
    }

    @Test
    void roundTripThroughJsonStringAndParseObject() {
        Map<String, Object> source = Map.of("name", "shiyu", "age", 29);

        String json = JSONUtils.toJsonString(source);

        assertThat(json).contains("\"name\":\"shiyu\"");
        assertThat(JSONUtils.parseObject(json, Map.class)).containsEntry("name", "shiyu");
    }

    @Test
    void parseObjectReturnsNullForBlankText() {
        assertThat(JSONUtils.parseObject("", Map.class)).isNull();
        assertThat(JSONUtils.parseObject("   ", Map.class)).isNull();
    }

    @Test
    void parseObjectFromBytesHandlesEmptyInput() {
        assertThat(JSONUtils.parseObject((byte[]) null, Map.class)).isNull();
        assertThat(JSONUtils.parseObject(new byte[0], Map.class)).isNull();
        assertThat(JSONUtils.parseObject("{\"a\":1}".getBytes(), Map.class))
                .containsEntry("a", 1);
    }

    @Test
    void parseObjectRejectsInvalidJson() {
        assertThatThrownBy(() -> JSONUtils.parseObject("{not json", Map.class))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void parseMapAndConvertValue() {
        assertThat(JSONUtils.parseMap("{\"k\":\"v\"}")).containsEntry("k", "v");
        assertThat(JSONUtils.parseMap("")).isNull();
        assertThat(JSONUtils.convertValue(null, Map.class)).isNull();
        assertThat(JSONUtils.convertValue(Map.of("a", 1), Map.class)).containsEntry("a", 1);
    }

    @Test
    void parseArrayReturnsEmptyListForBlankText() {
        assertThat(JSONUtils.parseArray("", Integer.class)).isEmpty();
        assertThat(JSONUtils.parseArray("[1,2,3]", Integer.class))
                .containsExactly(1, 2, 3);
    }

    @Test
    void toPrettyJsonStringContainsLineBreaks() {
        String pretty = JSONUtils.toPrettyJsonString(Map.of("a", 1));

        assertThat(pretty).contains("\n").contains("\"a\"");
        assertThat(JSONUtils.toPrettyJsonString(null)).isNull();
    }

    @Test
    void extractJsonFragmentFromMarkdownFence() {
        String raw = "思考过程……\n```json\n{\"a\":1}\n```\n结束";

        assertThat(JSONUtils.extractJsonFragment(raw)).isEqualTo("{\"a\":1}");
    }

    @Test
    void extractJsonFragmentFromPlainText() {
        assertThat(JSONUtils.extractJsonFragment("prefix {\"a\":[1,2]} suffix"))
                .isEqualTo("{\"a\":[1,2]}");
    }

    @Test
    void extractJsonFragmentRejectsEmptyOrMissingJson() {
        assertThatThrownBy(() -> JSONUtils.extractJsonFragment(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JSONUtils.extractJsonFragment("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JSONUtils.extractJsonFragment("no json here"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JSONUtils.extractJsonFragment("{\"a\":1"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
