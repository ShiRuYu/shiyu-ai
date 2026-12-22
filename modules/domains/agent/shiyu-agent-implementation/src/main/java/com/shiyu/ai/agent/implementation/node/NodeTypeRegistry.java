package com.shiyu.ai.agent.implementation.node;

import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.implementation.node.agent.AgentCallConfig;
import com.shiyu.ai.agent.implementation.node.condition.ConditionConfig;
import com.shiyu.ai.agent.implementation.node.intent.IntentConfig;
import com.shiyu.ai.agent.implementation.node.llm.LlmCallConfig;
import com.shiyu.ai.agent.implementation.node.memory.LongTermMemoryConfig;
import com.shiyu.ai.agent.implementation.node.memory.MemoryRetrievalConfig;
import com.shiyu.ai.agent.implementation.node.memory.ShortTermMemoryConfig;
import com.shiyu.ai.agent.implementation.node.output.OutputFormatConfig;
import com.shiyu.ai.agent.implementation.node.rag.RagEnhancementConfig;
import com.shiyu.ai.agent.implementation.node.rag.RagRetrievalConfig;
import com.shiyu.ai.agent.implementation.node.tool.ToolCallConfig;
import com.shiyu.ai.agent.implementation.node.transform.TransformConfig;
import com.shiyu.ai.agent.implementation.vo.NodeTypeMetaVO;
import com.shiyu.ai.agent.implementation.web.api.DataSourceApiConstants;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内置节点类型的元数据注册表：Config 类、展示颜色与字段元数据在
 * {@link #buildBuiltIns()} 中一次收齐，AgentLoader（图配置解析）、
 * AgentAdminServiceImpl（节点类型元数据接口）与 NodeInstanceFactory（配置转换）
 * 均查此表，不再各自维护映射副本。
 *
 * <p>本表只承载元数据，不参与节点创建：创建统一走契约 {@code NodeCreator} Bean
 * （含无依赖类型的创建器），自定义类型由其创建器 Bean 注册、配置类回退基础
 * {@link NodeConfig}，颜色与字段元数据取默认值。
 */
public final class NodeTypeRegistry {

    /** 未注册类型（自定义类型）的展示颜色，与原 AgentAdminServiceImpl 默认色一致。 */
    private static final String DEFAULT_COLOR = "#757575";

    private static final Map<NodeType, TypeInfo<?>> BUILT_INS = buildBuiltIns();

    /**
     * 查询内置节点类型的 Config 类；未注册类型回退到基础 {@link NodeConfig}，
     * 与原 AgentLoader switch 的 default 分支一致。
     *
     * @param nodeType 节点类型，可为自定义类型
     * @return 对应 Config 类，未注册时为 {@code NodeConfig.class}
     */
    public static Class<? extends NodeConfig> configClass(NodeType nodeType) {
        TypeInfo<?> info = nodeType == null ? null : BUILT_INS.get(nodeType);
        return info == null ? NodeConfig.class : info.configClass();
    }

    /**
     * 查询内置节点类型的展示颜色；未注册类型回退默认灰。
     *
     * @param nodeType 节点类型，可为自定义类型
     * @return 展示颜色（十六进制色值）
     */
    public static String color(NodeType nodeType) {
        TypeInfo<?> info = nodeType == null ? null : BUILT_INS.get(nodeType);
        return info == null ? DEFAULT_COLOR : info.color();
    }

    /**
     * 查询内置节点类型的字段元数据；未注册类型返回空列表。
     * 每次返回独立副本，调用方修改不影响注册表。
     *
     * @param nodeType 节点类型，可为自定义类型
     * @return 字段元数据副本列表
     */
    public static List<NodeTypeMetaVO.FieldMeta> fieldMetas(NodeType nodeType) {
        TypeInfo<?> info = nodeType == null ? null : BUILT_INS.get(nodeType);
        if (info == null) {
            return List.of();
        }
        return info.fields().stream().map(NodeTypeRegistry::copyFieldMeta).toList();
    }

    private static NodeTypeMetaVO.FieldMeta copyFieldMeta(NodeTypeMetaVO.FieldMeta meta) {
        NodeTypeMetaVO.DataSourceConfig source = meta.getSource();
        return NodeTypeMetaVO.FieldMeta.builder()
                .key(meta.getKey())
                .label(meta.getLabel())
                .type(meta.getType())
                .defaultValue(meta.getDefaultValue())
                .required(meta.getRequired())
                .options(meta.getOptions() == null ? null : new LinkedHashMap<>(meta.getOptions()))
                .description(meta.getDescription())
                .source(
                        source == null
                                ? null
                                : new NodeTypeMetaVO.DataSourceConfig(
                                        source.getType(),
                                        source.getUrl(),
                                        source.getDictType(),
                                        source.getLabelKey(),
                                        source.getValueKey(),
                                        source.getDependsOn()))
                .build();
    }

    private static Map<NodeType, TypeInfo<?>> buildBuiltIns() {
        Map<NodeType, TypeInfo<?>> registry = new LinkedHashMap<>();
        registerBuiltIn(
                registry,
                NodeType.DEFAULT,
                NodeConfig.class,
                "#757575",
                List.of());
        registerBuiltIn(
                registry,
                NodeType.INTENT,
                IntentConfig.class,
                "#FF9800",
                List.of(
                        fieldWithSource(
                                field("category", "意图分类", "select", "", false, "意图分类"),
                                new NodeTypeMetaVO.DataSourceConfig(
                                        "dict",
                                        null,
                                        "INTENT_CATEGORY",
                                        "dictLabel",
                                        "dictValue",
                                        null)),
                        field("confidenceThreshold", "置信度阈值", "number", 0.75, false, "意图识别的最低置信度"),
                        fieldWithSource(
                                field("platform", "AI平台", "select", "", false, "选择AI平台"),
                                new NodeTypeMetaVO.DataSourceConfig(
                                        "api",
                                        DataSourceApiConstants.PLATFORM_ENABLED,
                                        null,
                                        "name",
                                        "code",
                                        null)),
                        fieldWithSource(
                                field("modelName", "模型名称", "select", "", false, "选择模型"),
                                new NodeTypeMetaVO.DataSourceConfig(
                                        "api",
                                        DataSourceApiConstants.MODEL_BY_PLATFORM,
                                        null,
                                        "displayName",
                                        "modelName",
                                        "platform"))));
        registerBuiltIn(
                registry,
                NodeType.RAG_RETRIEVAL,
                RagRetrievalConfig.class,
                "#2196F3",
                List.of(
                        fieldWithSource(
                                field(
                                        "spaceIds",
                                        "知识空间",
                                        "select",
                                        List.of(),
                                        false,
                                        "为空时检索当前用户所有有权限空间"),
                                new NodeTypeMetaVO.DataSourceConfig(
                                        "api",
                                        "/api/knowledge/spaces/options",
                                        null,
                                        "name",
                                        "id",
                                        null)),
                        field(
                                "sourceTypes",
                                "内容来源",
                                "select",
                                List.of("DOCUMENT", "KNOWLEDGE_ENTRY"),
                                false,
                                Map.of(
                                        "multiple",
                                        true,
                                        "options",
                                        Map.of("DOCUMENT", "文档", "KNOWLEDGE_ENTRY", "知识条目"))),
                        field(
                                "retrievalMode",
                                "检索模式",
                                "select",
                                "HYBRID",
                                false,
                                Map.of(
                                        "options",
                                        Map.of("KEYWORD", "关键词", "VECTOR", "向量", "HYBRID", "混合"))),
                        field("candidateTopK", "候选数量", "number", 20, false, "各空间召回候选数"),
                        field("topK", "最终数量", "number", 5, false, "最终返回的结果数量"),
                        field("scoreThreshold", "最低分数", "number", 0, false, "最低检索分数"),
                        field("enableRerank", "启用重排", "boolean", true, false, "是否使用重排模型"),
                        field("rerankTopK", "重排保留数", "number", 5, false, "重排后保留上限，与最终数量取小")));
        registerBuiltIn(
                registry,
                NodeType.RAG_ENHANCEMENT,
                RagEnhancementConfig.class,
                "#2196F3",
                List.of(
                        field(
                                "enhancementStrategy",
                                "增强策略",
                                "select",
                                "SUMMARIZATION",
                                false,
                                Map.of("options", List.of("SUMMARIZATION", "CHUNKING", "HYBRID"))),
                        field("contextWindowSize", "上下文窗口", "number", 3, false, "上下文窗口大小"),
                        field("maxLength", "最大长度", "number", 2000, false, "输出最大长度"),
                        field("addContext", "添加上下文", "boolean", true, false, "是否添加上下文")));
        registerBuiltIn(
                registry,
                NodeType.MEMORY_SHORT_TERM,
                ShortTermMemoryConfig.class,
                "#795548",
                List.of(
                        field("maxMessages", "最大消息数", "number", 10, false, "滑动窗口回读的最近消息条数"),
                        field("enableSlidingWindow", "滑动窗口", "boolean", true, false, "启用时只回读最近最大消息数条，关闭时回读全部"),
                        field(
                                "messageExpiryTime",
                                "消息过期时间(ms)",
                                "number",
                                3600000L,
                                false,
                                "消息最大存活时长，回读时过期消息被过滤清理，小于等于 0 不过滤")));
        registerBuiltIn(
                registry,
                NodeType.MEMORY_LONG_TERM,
                LongTermMemoryConfig.class,
                "#795548",
                List.of());
        registerBuiltIn(
                registry,
                NodeType.MEMORY_RETRIEVAL,
                MemoryRetrievalConfig.class,
                "#795548",
                List.of());
        registerBuiltIn(
                registry,
                NodeType.LLM_CALL,
                LlmCallConfig.class,
                "#4CAF50",
                List.of(
                        fieldWithSource(
                                field("platform", "AI平台", "select", "", false, "选择AI平台"),
                                new NodeTypeMetaVO.DataSourceConfig(
                                        "api",
                                        DataSourceApiConstants.PLATFORM_ENABLED,
                                        null,
                                        "name",
                                        "code",
                                        null)),
                        fieldWithSource(
                                field("modelName", "模型名称", "select", "", false, "选择模型"),
                                new NodeTypeMetaVO.DataSourceConfig(
                                        "api",
                                        DataSourceApiConstants.MODEL_BY_PLATFORM,
                                        null,
                                        "displayName",
                                        "modelName",
                                        "platform")),
                        field("temperature", "温度参数", "number", 0.7, false, "控制输出随机性(0-2)"),
                        field("maxTokens", "最大Token数", "number", 4096, false, "输出最大长度"),
                        field("topP", "Top-P", "number", 0.9, false, "核采样参数"),
                        field("systemPrompt", "系统提示词", "textarea", "", false, "系统级别的指令"),
                        field("defaultPrompt", "默认提示词", "textarea", "", false, "默认的用户提示词"),
                        field(
                                "promptTemplate",
                                "提示词模板",
                                "textarea",
                                "",
                                false,
                                "支持{context}{query}占位符"),
                        field("stream", "流式输出", "boolean", false, false, "是否使用流式输出")));
        registerBuiltIn(
                registry,
                NodeType.TOOL_CALL,
                ToolCallConfig.class,
                "#9C27B0",
                List.of(
                        field("toolName", "工具名称", "text", "", true, "调用的工具标识，如 CALCULATOR、WEATHER；非内置工具默认需审批"),
                        field(
                                "toolType",
                                "风险等级",
                                "select",
                                "NORMAL",
                                false,
                                Map.of(
                                        "options",
                                        Map.of(
                                                "NORMAL", "普通（直接执行）",
                                                "HIGH_RISK", "高风险（执行前人工审批）"))),
                        field(
                                "requireApproval",
                                "执行前人工审批",
                                "boolean",
                                false,
                                false,
                                "开启后工具调用先进入工具审批，批准后才执行"),
                        field("toolTimeout", "超时时间(ms)", "number", 10000L, false, "工具调用超时")));
        registerBuiltIn(
                registry,
                NodeType.CONDITION,
                ConditionConfig.class,
                "#FF5722",
                List.of(
                        field("conditionExpression", "条件表达式", "textarea", "", false, "条件判断表达式"),
                        field(
                                "conditionType",
                                "条件类型",
                                "select",
                                "EXPRESSION",
                                false,
                                Map.of("options", List.of("EXPRESSION", "INTENT_ROUTING")))));
        registerBuiltIn(
                registry,
                NodeType.TRANSFORM,
                TransformConfig.class,
                "#607D8B",
                List.of(
                        field(
                                "transformType",
                                "转换类型",
                                "select",
                                "JSON_TO_XML",
                                false,
                                Map.of(
                                        "options",
                                        List.of("JSON_TO_XML", "XML_TO_JSON", "TEMPLATE"))),
                        field("template", "转换模板", "textarea", "", false, "转换规则模板")));
        registerBuiltIn(
                registry,
                NodeType.OUTPUT_FORMAT,
                OutputFormatConfig.class,
                "#00BCD4",
                List.of(
                        field(
                                "outputFormat",
                                "输出格式",
                                "select",
                                "TEXT",
                                false,
                                Map.of("options", List.of("TEXT", "JSON", "MARKDOWN", "HTML"))),
                        field("template", "格式化模板", "textarea", "", false, "输出格式化模板"),
                        field("prettyPrint", "美化输出", "boolean", true, false, "是否美化格式")));
        registerBuiltIn(
                registry,
                NodeType.AGENT_CALL,
                AgentCallConfig.class,
                "#E91E63",
                List.of(
                        fieldWithSource(
                                field(
                                        "targetAgentId",
                                        "目标Agent",
                                        "select",
                                        "",
                                        true,
                                        "选择已存在的Agent"),
                                new NodeTypeMetaVO.DataSourceConfig(
                                        "api",
                                        DataSourceApiConstants.AGENT_LIST_ALL,
                                        null,
                                        "name",
                                        "code",
                                        null)),
                        field("agentTimeout", "超时时间(ms)", "number", 30000L, false, "Agent调用超时"),
                        field("async", "异步调用", "boolean", false, false, "是否异步调用")));
        return Map.copyOf(registry);
    }

    private static <T extends NodeConfig> void registerBuiltIn(
            Map<NodeType, TypeInfo<?>> registry,
            NodeType nodeType,
            Class<T> configClass,
            String color,
            List<NodeTypeMetaVO.FieldMeta> fields) {
        registry.put(nodeType, new TypeInfo<>(configClass, color, List.copyOf(fields)));
    }

    @SuppressWarnings("unchecked")
    private static NodeTypeMetaVO.FieldMeta field(
            String key,
            String label,
            String type,
            Object defaultValue,
            boolean required,
            Object extra) {
        return NodeTypeMetaVO.FieldMeta.builder()
                .key(key)
                .label(label)
                .type(type)
                .defaultValue(defaultValue)
                .required(required)
                .description(extra instanceof String text ? text : "")
                .options(extra instanceof Map ? (Map<String, Object>) extra : null)
                .build();
    }

    private static NodeTypeMetaVO.FieldMeta fieldWithSource(
            NodeTypeMetaVO.FieldMeta meta, NodeTypeMetaVO.DataSourceConfig source) {
        meta.setSource(source);
        return meta;
    }

    /**
     * 单个节点类型的注册数据：Config 类、兜底创建器、展示颜色与字段元数据。
     */
    record TypeInfo<T extends NodeConfig>(
            Class<T> configClass,
            String color,
            List<NodeTypeMetaVO.FieldMeta> fields) {}
}
