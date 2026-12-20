package com.shiyu.ai.tooling.implementation.tool;

import static org.junit.jupiter.api.Assertions.*;


import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Map;

/**
 * 验证工具服务：未知工具即使图内正常调用也需审批、描述符注册表是单一事实源、名称与未知工具校验、内置工具执行与必填参数、算术求值含错误、可选默认值与随机边界归一化、无执行器时如实报告。
 */
class ToolServiceImplTest {
    private ToolServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ToolServiceImpl();
        service.init();
    }

    @Test
    void unknownToolsRequireApprovalEvenWhenGraphCallsThemNormal() {
        assertFalse(service.requiresApproval("CALCULATOR"));
        assertTrue(service.requiresApproval("missing-tool"));
        assertTrue(service.requiresApproval(null));
    }

    @Test
    void descriptorRegistryIsTheSingleSourceOfTruth() {
        // 内置工具注册进描述符注册表：MCP 市场与 ToolService 读到同一份数据，不再漂移。
        assertNotNull(service.getDescriptorRegistry().getTool("CALCULATOR"));
        assertEquals(
                service.listToolDescriptors().size(),
                service.getDescriptorRegistry().listTools().size());
        assertEquals(
                service.listTools().size(), service.getDescriptorRegistry().listTools().size());
        assertTrue(
                service.getDescriptorRegistry().listTools().stream()
                        .anyMatch(t -> t.getName().equals("CALCULATOR")));
        assertNull(service.getToolDefinition("missing-tool"));
    }

    @Test
    void validatesNamesAndUnknownTools() {
        assertFalse(service.execute(null, Map.of()).success());
        assertFalse(service.execute("  ", Map.of()).success());
        var unknown = service.execute("MISSING", Map.of());
        assertFalse(unknown.success());
        assertTrue(unknown.errorMessage().contains("未知工具"));
    }

    @Test
    void executesBuiltinToolsAndReportsRequiredParameters() {
        var missingWeather = service.execute("WEATHER", Map.of());
        assertFalse(missingWeather.success());
        assertTrue(missingWeather.errorMessage().contains("location"));
        var invalidWeather = service.execute("WEATHER", Map.of("location", 123));
        assertFalse(invalidWeather.success());
        assertTrue(invalidWeather.errorMessage().contains("类型"));
        var weather = service.execute("WEATHER", Map.of("location", "上海"));
        assertFalse(weather.success());
        assertTrue(weather.errorMessage().contains("天气查询暂不可用"));

        var text = service.execute("TEXT_STATS", Map.of("text", "你好 world\n第二行"));
        assertTrue(text.success());
        Map<?, ?> textResult = (Map<?, ?>) ((Map<?, ?>) text.result()).get("result");
        assertEquals(2, textResult.get("line_count"));
        assertEquals(5, textResult.get("chinese_char_count"));
        assertEquals(6, textResult.get("word_count"));

        var date = service.execute("DATETIME", Map.of("timezone", "Asia/Shanghai"));
        assertTrue(date.success());
        assertEquals(
                "Asia/Shanghai",
                ((Map<?, ?>) ((Map<?, ?>) date.result()).get("result")).get("timezone_id"));
        assertTrue(service.execute("DATETIME", Map.of()).success());
    }

    @Test
    void evaluatesArithmeticIncludingErrors() {
        assertEquals(
                7.0,
                ((Map<?, ?>)
                                ((Map<?, ?>)
                                                service.execute(
                                                                "CALCULATOR",
                                                                Map.of("expression", "1+2*3"))
                                                        .result())
                                        .get("result"))
                        .get("result"));
        assertEquals(
                5.0,
                ((Map<?, ?>)
                                ((Map<?, ?>)
                                                service.execute(
                                                                "CALCULATOR",
                                                                Map.of("expression", "-(2-7)"))
                                                        .result())
                                        .get("result"))
                        .get("result"));
        assertEquals(
                3.0,
                ((Map<?, ?>)
                                ((Map<?, ?>)
                                                service.execute(
                                                                "CALCULATOR",
                                                                Map.of("expression", "(8+4)/4"))
                                                        .result())
                                        .get("result"))
                        .get("result"));
        assertTrue(
                ((Map<?, ?>)
                                ((Map<?, ?>)
                                                service.execute(
                                                                "CALCULATOR",
                                                                Map.of("expression", "1/0"))
                                                        .result())
                                        .get("result"))
                        .containsKey("error"));
        Map<?, ?> invalidExpression =
                (Map<?, ?>)
                        ((Map<?, ?>)
                                        service.execute("CALCULATOR", Map.of("expression", "1+a"))
                                                .result())
                                .get("result");
        assertEquals("计算失败，请检查表达式后重试", invalidExpression.get("error"));
        assertFalse(String.valueOf(invalidExpression.get("error")).contains("非法字符"));
        assertTrue(
                ((Map<?, ?>)
                                ((Map<?, ?>)
                                                service.execute(
                                                                "CALCULATOR",
                                                                Map.of("expression", "(1+2"))
                                                        .result())
                                        .get("result"))
                        .containsKey("error"));
        assertTrue(
                ((Map<?, ?>)
                                ((Map<?, ?>)
                                                service.execute(
                                                                "CALCULATOR",
                                                                Map.of("expression", "1)"))
                                                        .result())
                                        .get("result"))
                        .containsKey("error"));
        assertTrue(
                ((Map<?, ?>)
                                ((Map<?, ?>)
                                                service.execute(
                                                                "CALCULATOR",
                                                                Map.of("expression", "."))
                                                        .result())
                                        .get("result"))
                        .containsKey("error"));
    }

    @Test
    void appliesOptionalDefaultsAndNormalizesRandomBounds() {
        var random = service.execute("RANDOM", Map.of("min", 4, "max", 4));
        assertTrue(random.success());
        assertEquals(4, ((Map<?, ?>) ((Map<?, ?>) random.result()).get("result")).get("value"));
        var invalidRandom = service.execute("RANDOM", Map.of("min", "4"));
        assertFalse(invalidRandom.success());
        assertTrue(invalidRandom.errorMessage().contains("类型"));
        var reversed = service.execute("RANDOM", Map.of("min", 9, "max", 3));
        assertTrue(reversed.success());
        Map<?, ?> result = (Map<?, ?>) ((Map<?, ?>) reversed.result()).get("result");
        assertEquals(3, result.get("min"));
        assertEquals(9, result.get("max"));
        assertTrue(service.execute("RANDOM", Map.of()).success());
    }

    @Test
    void reportsMissingExecutorWhenDescriptorHasNoExecutor() throws Exception {
        Field executors = ToolServiceImpl.class.getDeclaredField("executorRegistry");
        executors.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, Object> executorRegistry = (Map<String, Object>) executors.get(service);
        executorRegistry.remove("RANDOM");
        var missingExecutor = service.execute("RANDOM", Map.of());
        assertFalse(missingExecutor.success());
        assertTrue(missingExecutor.errorMessage().contains("未注册执行器"));
    }

}
