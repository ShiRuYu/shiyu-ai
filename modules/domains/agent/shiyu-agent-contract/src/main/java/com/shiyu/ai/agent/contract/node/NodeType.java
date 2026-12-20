package com.shiyu.ai.agent.contract.node;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 节点类型标识：内置 13 种类型（默认、意图、RAG、记忆、LLM、工具、条件、
 * 转换、输出格式化、Agent 调用等）以静态常量给出，未知编码可建为扩展类型。
 * 相等性只看 {@code code}，因此同编码的内置与扩展实例视为同一类型，
 * 节点工厂据此按类型分发创建器。
 */
public final class NodeType {

    public static final NodeType DEFAULT = builtIn("DEFAULT", "默认节点", "基础节点类型");
    public static final NodeType INTENT = builtIn("INTENT", "意图识别节点", "识别和处理用户意图");
    public static final NodeType RAG_RETRIEVAL = builtIn("RAG_RETRIEVAL", "RAG 检索节点", "从知识库检索信息");
    public static final NodeType RAG_ENHANCEMENT = builtIn("RAG_ENHANCEMENT", "RAG 增强节点", "对检索结果增强处理");
    public static final NodeType MEMORY_SHORT_TERM = builtIn("MEMORY_SHORT_TERM", "短期记忆节点", "存储最近对话历史");
    public static final NodeType MEMORY_LONG_TERM = builtIn("MEMORY_LONG_TERM", "长期记忆节点", "存储重要信息");
    public static final NodeType MEMORY_RETRIEVAL = builtIn("MEMORY_RETRIEVAL", "记忆检索节点", "从记忆检索信息");
    public static final NodeType LLM_CALL = builtIn("LLM_CALL", "LLM 调用节点", "调用大语言模型");
    public static final NodeType TOOL_CALL = builtIn("TOOL_CALL", "工具调用节点", "调用外部工具");
    public static final NodeType CONDITION = builtIn("CONDITION", "条件判断节点", "根据条件决定路径");
    public static final NodeType TRANSFORM = builtIn("TRANSFORM", "数据转换节点", "数据格式转换");
    public static final NodeType OUTPUT_FORMAT = builtIn("OUTPUT_FORMAT", "输出格式化节点", "格式化输出");
    public static final NodeType AGENT_CALL = builtIn("AGENT_CALL", "Agent 调用节点", "调用其他 Agent");

    private static final NodeType[] BUILT_INS = {
        DEFAULT,
        INTENT,
        RAG_RETRIEVAL,
        RAG_ENHANCEMENT,
        MEMORY_SHORT_TERM,
        MEMORY_LONG_TERM,
        MEMORY_RETRIEVAL,
        LLM_CALL,
        TOOL_CALL,
        CONDITION,
        TRANSFORM,
        OUTPUT_FORMAT,
        AGENT_CALL
    };

    private static final Map<String, NodeType> BUILT_INS_BY_CODE = indexBuiltIns();

    /** 类型编码，相等的唯一依据。 */
    private final String code;
    /** 展示名称。 */
    private final String name;
    /** 类型用途说明。 */
    private final String description;
    /** 是否为平台内置类型。 */
    private final boolean builtIn;

    /**
     * 以编码创建扩展节点类型：名称取编码本身，描述固定为「扩展节点类型」。
     *
     * @param code 类型编码，不能为空白，否则抛 {@link IllegalArgumentException}
     */
    public NodeType(String code) {
        this(code, code, "扩展节点类型", false);
    }

    private NodeType(String code, String name, String description, boolean builtIn) {
        this.code = requireText(code, "节点类型编码");
        this.name = requireText(name, "节点类型名称");
        this.description = description == null ? "" : description;
        this.builtIn = builtIn;
    }

    private static NodeType builtIn(String code, String name, String description) {
        return new NodeType(code, name, description, true);
    }

    /**
     * 创建扩展（非内置）节点类型。
     *
     * @param code 类型编码，不能为空白
     * @param name 展示名称，不能为空白
     * @param description 类型说明，为 null 时按空串保存
     * @return builtIn 为 false 的新类型实例
     */
    public static NodeType custom(String code, String name, String description) {
        return new NodeType(code, name, description, false);
    }

    /** 返回类型编码。
     *
     * @return 编码，图配置与持久化中以此标识节点类型
     */
    public String getCode() {
        return code;
    }

    /** 返回展示名称。
     *
     * @return 名称，如「LLM 调用节点」；扩展类型默认与编码相同
     */
    public String getName() {
        return name;
    }

    /** 返回类型用途说明。
     *
     * @return 说明文字，未提供时为空串
     */
    public String getDescription() {
        return description;
    }

    /** 判断是否为平台内置类型。
     *
     * @return 内置类型为 true；经 {@link #custom} 或构造器创建的扩展类型为 false
     */
    public boolean isBuiltIn() {
        return builtIn;
    }

    /**
     * 兼容枚举式调用的编码访问器。
     *
     * @return 类型编码（同 {@link #getCode()}，不是展示名称）
     */
    public String name() {
        return code;
    }

    /**
     * 返回全部内置节点类型（不含扩展类型）。
     *
     * @return 内置类型数组的副本，修改不影响内部登记表
     */
    public static NodeType[] values() {
        return BUILT_INS.clone();
    }

    /**
     * 按编码解析节点类型：命中内置编码返回对应常量，未知编码建为扩展类型。
     *
     * @param code 类型编码，为 null 或空白时返回 {@link #DEFAULT}
     * @return 内置常量或新建的扩展类型
     */
    public static NodeType fromCode(String code) {
        if (code == null || code.isBlank()) return DEFAULT;
        NodeType builtIn = BUILT_INS_BY_CODE.get(code);
        return builtIn != null ? builtIn : custom(code, code, "扩展节点类型");
    }

    /**
     * 按编码解析内置节点类型，不创建扩展类型。
     *
     * @param code 类型编码，为 null、空白或非内置编码时返回 {@code defaultType}
     * @param defaultType 未命中时的回退类型，可为 null
     * @return 命中的内置常量，或 {@code defaultType}
     */
    public static NodeType fromCode(String code, NodeType defaultType) {
        if (code == null || code.isBlank()) return defaultType;
        NodeType builtIn = BUILT_INS_BY_CODE.get(code);
        return builtIn != null ? builtIn : defaultType;
    }

    private static Map<String, NodeType> indexBuiltIns() {
        Map<String, NodeType> index = new LinkedHashMap<>();
        for (NodeType type : BUILT_INS) {
            index.put(type.code, type);
        }
        return Map.copyOf(index);
    }

    private static String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + "不能为空");
        }
        return value;
    }

    /**
     * 仅按编码判等，名称、描述与是否内置不参与比较。
     *
     * @param other 待比较对象
     * @return 对方为 NodeType 且编码相同时为 true
     */
    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof NodeType that && code.equals(that.code);
    }

    /** 计算哈希码，仅由编码决定。
     *
     * @return 与 {@link #equals(Object)} 判等口径一致的哈希值
     */
    @Override
    public int hashCode() {
        return Objects.hash(code);
    }

    /** 返回类型编码作为字符串表示。
     *
     * @return 类型编码
     */
    @Override
    public String toString() {
        return code;
    }
}
