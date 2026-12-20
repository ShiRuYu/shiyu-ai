package com.shiyu.ai.tooling.implementation.tool;

import com.shiyu.ai.tooling.contract.api.ToolService;
import com.shiyu.ai.tooling.contract.api.ToolService.ToolExecutionContext;
import com.shiyu.ai.tooling.implementation.tool.mcp.McpToolDescriptor;
import com.shiyu.ai.tooling.implementation.tool.mcp.McpToolDescriptor.ParameterInfo;
import com.shiyu.ai.tooling.implementation.tool.mcp.McpToolRegistry;

import jakarta.annotation.PostConstruct;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 工具执行服务：注册内置工具（天气、计算器、时间、随机数、文本统计），
 * 执行前校验参数；非内置或未知工具视为需要审批。
 *
 * <p>工具描述符的唯一事实来源是 {@link #descriptorRegistry}（即 MCP 工具市场看到
 * 的同一注册表）：注册/注销同时写描述符与执行器，查询直接读注册表，不再另维护
 * 一份快照，避免两边静默漂移。
 */
@Slf4j
@Service
public class ToolServiceImpl implements ToolService {

    /** 工具描述符的唯一事实来源；同时是 MCP 工具市场读到的注册表。 */
    private final McpToolRegistry descriptorRegistry = new McpToolRegistry();

    /** 工具名 → 执行器 */
    private final Map<String, BiFunction<Map<String, Object>, ToolExecutionContext, Object>> executorRegistry =
            new ConcurrentHashMap<>();

    /** 获取工具描述符的唯一事实来源（MCP 工具市场共用同一实例）。 */
    public McpToolRegistry getDescriptorRegistry() {
        return descriptorRegistry;
    }

    /**
     * 容器启动后注册全部内置工具到描述符注册表与执行器表。
     */
    @PostConstruct
    public void init() {
        log.info("初始化内存 Tool 服务，注册内置工具");
        registerBuiltinTools();
        log.info("内存 Tool 服务初始化完成，已注册 {} 个工具", descriptorRegistry.size());
    }

    // ======================== 兼容旧接口的工具定义包装 ========================

    /**
     * 兼容旧接口的工具定义视图，由 {@link McpToolDescriptor} 投影而来，
     * 仅保留名称、描述、参数与是否内置。
     */
    public record ToolDefinition(
            String name,
            String description,
            Map<String, ParameterDef> parameters,
            boolean builtin) {}

    /**
     * 旧接口的参数定义视图：类型、说明与是否必填，不含默认值。
     */
    public record ParameterDef(String type, String description, boolean required) {}

    private ToolDefinition toToolDefinition(McpToolDescriptor desc) {
        Map<String, ParameterDef> params =
                desc.getParameters() != null
                        ? desc.getParameters().entrySet().stream()
                                .collect(
                                        Collectors.toMap(
                                                Map.Entry::getKey,
                                                e ->
                                                        new ParameterDef(
                                                                e.getValue().type(),
                                                                e.getValue().description(),
                                                                e.getValue().required())))
                        : Map.of();
        return new ToolDefinition(desc.getName(), desc.getDescription(), params, desc.isBuiltin());
    }

    // ======================== 内置工具注册与查询 ========================

    /** 注册内置工具 */
    private void registerBuiltinTool(
            String name,
            String description,
            Map<String, ParameterInfo> parameters,
            Function<Map<String, Object>, Object> executor) {
        McpToolDescriptor descriptor =
                new McpToolDescriptor(
                        name,
                        description,
                        "builtin",
                        parameters != null ? parameters : Map.of(),
                        List.of("builtin"),
                        "builtin",
                        true);
        descriptorRegistry.register(descriptor);
        executorRegistry.put(name, (toolArguments, context) -> executor.apply(toolArguments));
    }

    /** 获取所有已注册的工具定义（兼容旧接口） */
    public List<ToolDefinition> listTools() {
        return descriptorRegistry.listTools().stream()
                .map(this::toToolDefinition)
                .collect(Collectors.toList());
    }

    /** 获取所有已注册的工具描述符 */
    public List<McpToolDescriptor> listToolDescriptors() {
        return descriptorRegistry.listTools();
    }

    /** 获取单个工具定义 */
    public ToolDefinition getToolDefinition(String name) {
        McpToolDescriptor desc = descriptorRegistry.getTool(name);
        return desc != null ? toToolDefinition(desc) : null;
    }

    /** 获取单个工具描述符 */
    public McpToolDescriptor getToolDescriptor(String name) {
        return descriptorRegistry.getTool(name);
    }

    // ======================== 工具执行 ========================

    @Override
    public boolean requiresApproval(String toolName) {
        McpToolDescriptor descriptor =
                toolName == null ? null : descriptorRegistry.getTool(toolName);
        return descriptor == null || !descriptor.isBuiltin();
    }

    /**
     * 以空执行上下文执行工具，参数校验与结果包装见三参重载。
     *
     * @param toolName 工具名称
     * @param parameters 工具参数，可空
     * @return 执行结果；成功时结果为含 {@code tool}/{@code result}/{@code executed_at}
     *         的 Map（执行器直接返回 {@link ToolExecutionResult} 时原样透传），
     *         未知工具、参数校验失败、无执行器或执行异常时 {@code success=false}
     *         并带错误信息，不抛异常
     */
    @Override
    public ToolExecutionResult execute(String toolName, Map<String, Object> parameters) {
        return execute(toolName, parameters, new ToolExecutionContext(null));
    }

    @Override
    public ToolExecutionResult execute(
            String toolName, Map<String, Object> parameters, ToolExecutionContext executionContext) {
        ToolExecutionContext context = executionContext == null
                ? new ToolExecutionContext(null)
                : executionContext;
        log.info(
                "工具调用: tool=[{}], paramNames={}, paramCount={}",
                toolName,
                parameters == null ? Set.of() : parameters.keySet(),
                parameters == null ? 0 : parameters.size());

        if (toolName == null || toolName.trim().isEmpty()) {
            return new ToolExecutionResult(false, null, "工具名称不能为空");
        }

        McpToolDescriptor def = descriptorRegistry.getTool(toolName);
        if (def == null) {
            return new ToolExecutionResult(
                    false,
                    null,
                    "未知工具: "
                            + toolName
                            + "，可用工具: "
                            + descriptorRegistry.listTools().stream()
                                    .map(McpToolDescriptor::getName)
                                    .collect(Collectors.toSet()));
        }

        // 参数校验
        String validationError = validateParameters(def, parameters);
        if (validationError != null) {
            return new ToolExecutionResult(false, null, "参数校验失败: " + validationError);
        }

        // 查找执行器
        BiFunction<Map<String, Object>, ToolExecutionContext, Object> executor =
                executorRegistry.get(toolName);
        if (executor == null) {
            return new ToolExecutionResult(false, null, "工具 [" + toolName + "] 未注册执行器");
        }

        try {
            Map<String, Object> mergedParams = mergeParameters(def, parameters);
            Object result = executor.apply(mergedParams, context);
            if (result instanceof ToolExecutionResult executionResult) {
                return executionResult;
            }

            Map<String, Object> enriched = new HashMap<>();
            enriched.put("tool", toolName);
            enriched.put("result", result);
            enriched.put("executed_at", System.currentTimeMillis());

            log.info("工具 [{}] 执行成功", toolName);
            return new ToolExecutionResult(true, enriched, null);

        } catch (Exception e) {
            log.error(
                    "工具执行异常: toolName={}, paramNames={}",
                    toolName,
                    parameters == null ? null : parameters.keySet(),
                    e);
            return new ToolExecutionResult(false, null, "工具执行失败，请稍后重试");
        }
    }

    // ======================== 内部 ========================

    private String validateParameters(McpToolDescriptor def, Map<String, Object> params) {
        if (def.getParameters() == null || def.getParameters().isEmpty()) {
            return null;
        }
        Map<String, Object> safeParams = params != null ? params : Map.of();
        for (Map.Entry<String, ParameterInfo> entry : def.getParameters().entrySet()) {
            String key = entry.getKey();
            ParameterInfo paramDef = entry.getValue();
            if (paramDef.required() && !safeParams.containsKey(key)) {
                return "缺少必填参数: " + key;
            }
            if (safeParams.containsKey(key) && safeParams.get(key) == null && paramDef.required()) {
                return "必填参数不能为 null: " + key;
            }
            if (safeParams.containsKey(key)
                    && safeParams.get(key) != null
                    && !matchesType(paramDef.type(), safeParams.get(key))) {
                return "参数类型错误: " + key + " 应为 " + paramDef.type();
            }
        }
        return null;
    }

    private boolean matchesType(String declaredType, Object value) {
        if (declaredType == null || declaredType.isBlank()) return true;
        return switch (declaredType.trim().toLowerCase(Locale.ROOT)) {
            case "string" -> value instanceof CharSequence;
            case "boolean", "bool" -> value instanceof Boolean;
            case "integer", "int", "long" ->
                    value instanceof Byte
                            || value instanceof Short
                            || value instanceof Integer
                            || value instanceof Long
                            || value instanceof java.math.BigInteger;
            case "number", "double", "float", "decimal" -> value instanceof Number;
            case "object", "map" -> value instanceof Map<?, ?>;
            case "array", "list" -> value instanceof Collection<?> || value.getClass().isArray();
            case "any", "objectany" -> true;
            default -> true;
        };
    }

    private Map<String, Object> mergeParameters(McpToolDescriptor def, Map<String, Object> params) {
        Map<String, Object> merged = new HashMap<>();
        if (params != null) {
            merged.putAll(params);
        }
        if (def.getParameters() != null) {
            for (String key : def.getParameters().keySet()) {
                merged.putIfAbsent(key, null);
            }
        }
        return merged;
    }

    // ======================== 内置工具 ========================

    private void registerBuiltinTools() {
        // 1. 天气查询
        registerBuiltinTool(
                "WEATHER",
                "查询指定城市的当前天气信息（当前未配置天气数据提供方）",
                Map.of("location", new ParameterInfo("string", "城市名称，如 北京、上海", true, null)),
                params ->
                        new ToolExecutionResult(
                                false,
                                null,
                                "天气查询暂不可用：未配置真实天气数据提供方"));

        // 2. 计算器
        registerBuiltinTool(
                "CALCULATOR",
                "执行基础的数学运算（加、减、乘、除）",
                Map.of("expression", new ParameterInfo("string", "数学表达式，如 1+2*3", true, null)),
                params -> {
                    String expr = ((String) params.get("expression")).trim();
                    try {
                        double result = evaluateSimpleExpression(expr);
                        return Map.of("expression", expr, "result", result);
                    } catch (Exception e) {
                        // 表达式是用户输入不入日志；长度+类型+消息足以区分语法错/除零。
                        log.warn(
                                "计算器表达式执行失败: expressionLength={}, errorType={},"
                                        + " errorMessage={}",
                                expr.length(),
                                e.getClass().getSimpleName(),
                                e.getMessage());
                        return Map.of("error", "计算失败，请检查表达式后重试", "expression", expr);
                    }
                });

        // 3. 时间日期
        registerBuiltinTool(
                "DATETIME",
                "获取当前日期和时间信息",
                Map.of(
                        "timezone",
                        new ParameterInfo("string", "时区，如 Asia/Shanghai（可选）", false, null)),
                params -> {
                    String tz = (String) params.get("timezone");
                    TimeZone zone = tz != null ? TimeZone.getTimeZone(tz) : TimeZone.getDefault();
                    return Map.of(
                            "datetime",
                                    LocalDateTime.now()
                                            .format(
                                                    DateTimeFormatter.ofPattern(
                                                            "yyyy-MM-dd HH:mm:ss")),
                            "timezone", zone.getDisplayName(),
                            "timezone_id", zone.getID(),
                            "timestamp", System.currentTimeMillis());
                });

        // 4. 随机数生成
        registerBuiltinTool(
                "RANDOM",
                "生成指定范围内的随机整数",
                Map.of(
                        "min", new ParameterInfo("integer", "最小值（包含），默认 0", false, 0),
                        "max", new ParameterInfo("integer", "最大值（包含），默认 100", false, 100)),
                params -> {
                    int min =
                            params.get("min") != null ? ((Number) params.get("min")).intValue() : 0;
                    int max =
                            params.get("max") != null
                                    ? ((Number) params.get("max")).intValue()
                                    : 100;
                    if (min > max) {
                        int t = min;
                        min = max;
                        max = t;
                    }
                    int value = min + new Random().nextInt(max - min + 1);
                    return Map.of("min", min, "max", max, "value", value);
                });

        // 5. 文本统计
        registerBuiltinTool(
                "TEXT_STATS",
                "统计文本的字数、字符数等信息",
                Map.of("text", new ParameterInfo("string", "要统计的文本", true, null)),
                params -> {
                    String text = (String) params.get("text");
                    return Map.of(
                            "char_count",
                            text.length(),
                            "word_count",
                            countWords(text),
                            "chinese_char_count",
                            text.replaceAll("[^\\u4e00-\\u9fa5]", "").length(),
                            "line_count",
                            text.split("\n").length);
                });
    }

    // ======================== 简易表达式求值器 ========================

    /**
     * 中文感知的词数：每个中文字符计 1 词，ASCII 字母数字连续串计 1 词。
     * 旧实现按空白切分，无空白的中文恒为 1。
     */
    private static int countWords(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fa5') {
                count++;
            }
        }
        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile("[A-Za-z0-9]+").matcher(text);
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static double evaluateSimpleExpression(String expr) {
        expr = expr.replaceAll("\\s+", "");
        if (!expr.matches("[0-9+\\-*/().]+")) {
            throw new IllegalArgumentException("表达式包含不支持的字符");
        }
        return new ExprParser(expr).parse();
    }

    /**
     * 计算器工具的递归下降表达式解析器：支持加、减、乘、除、括号与一元负号，
     * 乘除先于加减；除零、缺右括号或非法字符抛异常，由调用方转成错误结果。
     */
    private static class ExprParser {
        private final String input;
        /** 当前解析位置（字符下标）。 */
        private int pos;

        ExprParser(String input) {
            this.input = input;
            this.pos = 0;
        }

        double parse() {
            double result = parseAddSub();
            if (pos < input.length()) {
                throw new IllegalArgumentException("无法解析的字符位置 " + pos + ": " + input.charAt(pos));
            }
            return result;
        }

        private double parseAddSub() {
            double left = parseMulDiv();
            while (pos < input.length()) {
                char c = input.charAt(pos);
                if (c == '+') {
                    pos++;
                    left += parseMulDiv();
                } else if (c == '-') {
                    pos++;
                    left -= parseMulDiv();
                } else break;
            }
            return left;
        }

        private double parseMulDiv() {
            double left = parseAtom();
            while (pos < input.length()) {
                char c = input.charAt(pos);
                if (c == '*') {
                    pos++;
                    left *= parseAtom();
                } else if (c == '/') {
                    pos++;
                    double right = parseAtom();
                    if (right == 0) throw new ArithmeticException("除数不能为 0");
                    left /= right;
                } else break;
            }
            return left;
        }

        private double parseAtom() {
            if (pos >= input.length()) throw new IllegalArgumentException("表达式意外结束");
            char c = input.charAt(pos);
            if (c == '(') {
                pos++;
                double val = parseAddSub();
                if (pos >= input.length() || input.charAt(pos) != ')') {
                    throw new IllegalArgumentException("缺少右括号");
                }
                pos++;
                return val;
            }
            if (c == '-') {
                pos++;
                return -parseAtom();
            }
            if (c >= '0' && c <= '9') {
                int start = pos;
                while (pos < input.length()
                        && (Character.isDigit(input.charAt(pos)) || input.charAt(pos) == '.')) {
                    pos++;
                }
                return Double.parseDouble(input.substring(start, pos));
            }
            throw new IllegalArgumentException("意外的字符: " + c);
        }
    }
}
