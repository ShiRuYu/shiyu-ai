package com.shiyu.ai.common.foundation.utils;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.annotation.JacksonStdImpl;
import tools.jackson.databind.ext.javatime.deser.LocalDateTimeDeserializer;
import tools.jackson.databind.ext.javatime.ser.LocalDateTimeSerializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.jdk.NumberSerializer;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.io.File;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/**
 * 全局 Jackson JSON 工具：统一配置的共享 ObjectMapper 与序列化/反序列化快捷方法。
 *
 * <p>约定：忽略未知属性、空 Bean 不报错；LocalDateTime 用 {@code yyyy-MM-dd HH:mm:ss}；
 * Long/BigInteger 超出 JS 安全整数范围时输出为字符串，BigDecimal 输出为字符串。
 * 入参为空返回 null（parseArray 返回空列表）；解析失败抛 RuntimeException 包装原异常。
 */
public class JSONUtils {

    private static final ObjectMapper OBJECT_MAPPER =
            JsonMapper.builder()
                    .findAndAddModules()
                    // 禁止序列化时失败因未知属性导致的异常（兼容性更强）
                    .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    // 禁止序列化时将空对象转换为空 JSON 对象时抛出异常
                    .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
                    // 时间格式输出为字符串而不是时间戳
                    // 设置默认时区为系统默认
                    .defaultTimeZone(TimeZone.getDefault())
                    // 设置默认的属性命名策略（如驼峰转下划线等，可选）
                    // 设置可见性规则（如允许序列化 private 字段，可选）
                    // 注册 JavaTimeModule 并配置自定义序列化器
                    .addModule(
                            new SimpleModule()
                                    .addSerializer(Long.class, BigNumberSerializer.INSTANCE)
                                    .addSerializer(Long.TYPE, BigNumberSerializer.INSTANCE)
                                    .addSerializer(BigInteger.class, BigNumberSerializer.INSTANCE)
                                    .addSerializer(BigDecimal.class, ToStringSerializer.instance)
                                    .addSerializer(
                                            LocalDateTime.class,
                                            new LocalDateTimeSerializer(
                                                    DateTimeFormatter.ofPattern(
                                                            "yyyy-MM-dd HH:mm:ss")))
                                    .addDeserializer(
                                            LocalDateTime.class,
                                            new LocalDateTimeDeserializer(
                                                    DateTimeFormatter.ofPattern(
                                                            "yyyy-MM-dd HH:mm:ss"))))
                    .build();

    /** 全局共享的已配置 ObjectMapper，调用方不要再改其配置。 */
    public static ObjectMapper getObjectMapper() {
        return OBJECT_MAPPER;
    }

    /**
     * 对象转紧凑 JSON 字符串。
     *
     * @param object 待序列化对象，为 null 时返回 null
     * @return JSON 字符串
     */
    public static String toJsonString(Object object) {
        if (ObjectUtils.isNull(object)) {
            return null;
        }
        try {
            return OBJECT_MAPPER.writeValueAsString(object);
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 对象转带缩进的 JSON 字符串，便于日志/调试阅读。
     *
     * @param object 待序列化对象，为 null 时返回 null
     * @return 格式化后的 JSON 字符串
     */
    public static String toPrettyJsonString(Object object) {
        if (ObjectUtils.isNull(object)) {
            return null;
        }
        try {
            return OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(object);
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * JSON 文本反序列化为指定类型。
     *
     * @param text JSON 文本，空白时返回 null
     * @param clazz 目标类型
     * @return 反序列化结果
     */
    public static <T> T parseObject(String text, Class<T> clazz) {
        if (text.isBlank()) {
            return null;
        }
        try {
            return OBJECT_MAPPER.readValue(text, clazz);
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * JSON 字节数组反序列化为指定类型。
     *
     * @param bytes JSON 字节，为 null 或空时返回 null
     * @param clazz 目标类型
     * @return 反序列化结果
     */
    public static <T> T parseObject(byte[] bytes, Class<T> clazz) {
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        try {
            return OBJECT_MAPPER.readValue(bytes, clazz);
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * JSON 文本反序列化为泛型类型（如 List&lt;X&gt;、Map&lt;String,Object&gt;）。
     *
     * @param text JSON 文本，空白时返回 null
     * @param typeReference 目标泛型类型引用
     * @return 反序列化结果
     */
    public static <T> T parseObject(String text, TypeReference<T> typeReference) {
        if (text.isBlank()) {
            return null;
        }
        try {
            return OBJECT_MAPPER.readValue(text, typeReference);
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * JSON 文本解析为 Map。
     *
     * @param text JSON 文本，空白时返回 null
     * @return 键值 Map
     */
    public static Map<String, Object> parseMap(String text) {
        return parseObject(text, new TypeReference<Map<String, Object>>() {});
    }

    /**
     * 对象间类型转换（经 Jackson 中间表示，如 Map 转 Bean）。
     *
     * @param fromValue 源对象，为 null 时返回 null
     * @param toValueType 目标类型
     * @return 转换结果
     */
    public static <T> T convertValue(Object fromValue, Class<T> toValueType) {
        if (fromValue == null) {
            return null;
        }
        try {
            return OBJECT_MAPPER.convertValue(fromValue, toValueType);
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * JSON 数组文本反序列化为列表。
     *
     * @param text JSON 数组文本，空白时返回空列表
     * @param clazz 元素类型
     * @return 元素列表
     */
    public static <T> List<T> parseArray(String text, Class<T> clazz) {
        if (text.isBlank()) {
            return new ArrayList<>();
        }
        try {
            return OBJECT_MAPPER.readValue(
                    text,
                    OBJECT_MAPPER.getTypeFactory().constructCollectionType(List.class, clazz));
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 从 LLM 响应或任意字符串中提取第一个 JSON 片段（{} 或 []）。
     *
     * <p>通过括号匹配定位 JSON，不依赖任何外层包裹格式。 因此无论外层是 Markdown 代码块、{@code <|begin_of_box|>}、XML 还是纯文本，
     * 都能正确提取。支持转义引号内的括号，避免误判。
     *
     * @param raw 原始字符串（可为 null）
     * @return 提取的纯 JSON 字符串
     * @throws IllegalArgumentException 未找到有效的 JSON 起始括号或括号未闭合
     */
    public static String extractJsonFragment(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("输入字符串为空，无法提取 JSON");
        }
        String trimmed = raw.trim();
        // 定位第一个 JSON 起始括号
        int start = -1;
        char openChar = 0;
        char closeChar = 0;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '{') {
                start = i;
                openChar = '{';
                closeChar = '}';
                break;
            } else if (c == '[') {
                start = i;
                openChar = '[';
                closeChar = ']';
                break;
            }
        }
        if (start < 0) {
            throw new IllegalArgumentException("响应中未找到 JSON 起始字符（{ 或 [）");
        }

        // 括号匹配：找到对应的闭合括号
        int depth = 0;
        boolean inString = false;
        for (int i = start; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);

            // 跳过字符串内的内容（处理转义引号）
            if (c == '"' && (i == 0 || trimmed.charAt(i - 1) != '\\')) {
                inString = !inString;
                continue;
            }
            if (inString) {
                continue;
            }

            if (c == openChar) {
                depth++;
            } else if (c == closeChar) {
                depth--;
                if (depth == 0) {
                    return trimmed.substring(start, i + 1);
                }
            }
        }

        throw new IllegalArgumentException("JSON 括号未闭合，depth=" + depth);
    }

    /**
     * 读取 JSON 文件并解析为 Map。
     *
     * @param file JSON 文件
     * @return 键值 Map
     */
    public static Map<String, Object> parseMap(File file) {
        try {
            return OBJECT_MAPPER.readValue(
                    file, OBJECT_MAPPER.getTypeFactory().constructType(Map.class));
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }
    }

    /** 加载 JSON 文件（绝对路径）到 Map<String, Object> */
    public static Map<String, Object> loadJsonFile(String absolutePath) {
        try {
            File file = new File(absolutePath);
            if (!file.exists()) {
                throw new RuntimeException("JSON file not found at: " + absolutePath);
            }

            return JSONUtils.parseMap(file);
        } catch (Exception e) {
            throw new RuntimeException("Failed to load JSON config", e);
        }
    }

    /**
     * 大整数序列化器：JS 安全整数范围内输出数字，超出则输出字符串防前端精度丢失。
     */
    @JacksonStdImpl
    public static class BigNumberSerializer extends NumberSerializer {

        /** 根据 JS Number.MAX_SAFE_INTEGER 与 Number.MIN_SAFE_INTEGER 得来 */
        private static final long MAX_SAFE_INTEGER = 9007199254740991L;

        /** JS 最小安全整数，低于此值序列化为字符串。 */
        private static final long MIN_SAFE_INTEGER = -9007199254740991L;

        /** 提供实例 */
        public static final BigNumberSerializer INSTANCE = new BigNumberSerializer(Number.class);

        /**
         * 以目标数字类型构造序列化器。
         *
         * @param rawType 要序列化的数字类型，如 Long、BigInteger
         */
        public BigNumberSerializer(Class<? extends Number> rawType) {
            super(rawType);
        }

        /**
         * 写出数字：严格落在 JS 安全整数区间内写数字，否则写字符串。
         *
         * @param value 待写出的数字
         * @param gen JSON 生成器
         * @param provider 序列化上下文
         */
        @Override
        public void serialize(Number value, JsonGenerator gen, SerializationContext provider) {
            // 超出范围 序列化位字符串
            if (value.longValue() > MIN_SAFE_INTEGER && value.longValue() < MAX_SAFE_INTEGER) {
                super.serialize(value, gen, provider);
            } else {
                gen.writeString(value.toString());
            }
        }
    }
}
