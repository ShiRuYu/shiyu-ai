package com.shiyu.ai.agent.contract.node;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Agent 状态字段键的注册表与迁移工具。
 *
 * <p>每个 {@link FieldKey} 声明两样东西：字符串键（扁平命名，与历史键名一致，不做前缀分层——
 * 2026-11-27 定夺：只保留归属属性方案，键名改回原版）与归属属性 {@link FieldKey#owners()}（读写该键的节点类型）。
 * 框架内部键以下划线开头，仅运行时机制使用。
 * 按节点分配的旧 {@code *Fields} 枚举已删除——其内容已迁移到键的归属属性上，派生查询见
 * {@link FieldKey#keysOwnedBy(NodeType)}；一致性由 {@code FieldKeyOwnershipTest} 在 CI 中校验。
 *
 * @see NodeType
 * @see NodeInput
 * @see NodeOutput
 */
public interface NodeFields {

    // ========== 全局字段键枚举 ==========

    /**
     * 定义 Field Key 可用的枚举值及其业务语义。
     */
    enum FieldKey {
        // ==================== 输入字段 ====================

        /** 用户的原始输入文本 / 查询文本 */
        QUERY("query"),
        /** 平台/提供商（如 SILICON_FLOW, OLLAMA） */
        PLATFORM("platform", NodeType.LLM_CALL),
        /** 模型名称 */
        MODEL("model", NodeType.LLM_CALL),
        /** 用户 ID */
        USER_ID("userId"),
        /**
         * 处理标识。
         *
         * @return 处理结果。
         */
        TENANT_ID("tenantId"),
        /** 聊天类型（SYNC / STREAM） */
        CHAT_TYPE("chatType", NodeType.LLM_CALL),
        /** 工具名称 */
        TOOL_NAME("toolName", NodeType.TOOL_CALL),
        /** 工具类型 */
        TOOL_TYPE("toolType", NodeType.TOOL_CALL),
        /**
         * 处理ids。
         *
         * @return 处理结果。
         */
        SPACE_IDS("spaceIds", NodeType.RAG_RETRIEVAL),
        /** 记忆检索范围 */
        RETRIEVAL_SCOPE("retrievalScope", NodeType.MEMORY_RETRIEVAL),
        /** Top-K 检索数量 */
        TOP_K("topK", NodeType.MEMORY_RETRIEVAL),
        /** 相似度阈值 */
        SIMILARITY_THRESHOLD("similarityThreshold", NodeType.MEMORY_RETRIEVAL),
        /** 输入数据（通用） */
        INPUT("input", NodeType.TRANSFORM),
        /** 数据内容（通用） */
        DATA("data", NodeType.TRANSFORM),
        /** 文本内容 */
        TEXT("text", NodeType.TOOL_CALL, NodeType.TRANSFORM),
        /** 响应内容 */
        RESPONSE("response", NodeType.OUTPUT_FORMAT),
        /** 结果内容 */
        RESULT("result", NodeType.AGENT_CALL, NodeType.OUTPUT_FORMAT),
        /** 输出内容（通用） */
        OUTPUT("output", NodeType.OUTPUT_FORMAT),
        /** 答案文本 */
        ANSWER("answer", NodeType.OUTPUT_FORMAT),
        // ==================== 输出字段 ====================

        /** 识别到的意图代码 */
        INTENT_CODE("intentCode", NodeType.INTENT, NodeType.CONDITION, NodeType.TOOL_CALL),
        /** 意图名称 */
        INTENT_NAME("intentName", NodeType.INTENT, NodeType.TOOL_CALL),
        /** 置信度 */
        CONFIDENCE("confidence", NodeType.INTENT, NodeType.TOOL_CALL),
        /** 意图槽位映射 */
        SLOTS("slots", NodeType.INTENT, NodeType.TOOL_CALL),
        /** 下一个要执行的节点 ID */
        NEXT_NODE("nextNode", NodeType.INTENT, NodeType.CONDITION),
        /** 检索到的文档列表 */
        DOCUMENTS("documents", NodeType.RAG_RETRIEVAL, NodeType.RAG_ENHANCEMENT),
        /** 文档数量 */
        DOCUMENT_COUNT("documentCount", NodeType.RAG_RETRIEVAL),
        /**
         * 处理hits。
         *
         * @return 处理结果。
         */
        RETRIEVAL_HITS("retrievalHits", NodeType.RAG_RETRIEVAL),
        /**
         * 处理citations。
         *
         * @return 处理结果。
         */
        CITATIONS("citations", NodeType.RAG_RETRIEVAL),
        /**
         * 处理empty。
         *
         * @return 处理结果。
         */
        RETRIEVAL_EMPTY("retrievalEmpty", NodeType.RAG_RETRIEVAL),
        /** 上下文文本（RAG / 记忆的上下文拼接结果） */
        CONTEXT("context", NodeType.RAG_RETRIEVAL, NodeType.RAG_ENHANCEMENT),
        /** 记忆条目列表 */
        MEMORIES("memories", NodeType.MEMORY_RETRIEVAL),
        /** 记忆数量 */
        MEMORY_COUNT("memoryCount", NodeType.MEMORY_RETRIEVAL),
        /** 记忆上下文拼接文本 */
        MEMORY_CONTEXT("memoryContext", NodeType.MEMORY_RETRIEVAL),
        /** 工具执行结果 */
        TOOL_RESULT("toolResult", NodeType.TOOL_CALL),
        /** 条件判断结果布尔值 */
        CONDITION_RESULT("conditionResult", NodeType.CONDITION),
        /** 条件分支标识（"true"/"false"） */
        BRANCH("branch", NodeType.CONDITION),
        /** 格式化后的输出内容 */
        FORMATTED_CONTENT("formattedContent", NodeType.OUTPUT_FORMAT),
        /** 转换后的数据 */
        TRANSFORMED_DATA("transformedData", NodeType.TRANSFORM),
        /** 是否流式 */
        STREAM("stream", NodeType.LLM_CALL),
        /** 生成的文本内容（输出） */
        CONTENT("content", NodeType.LLM_CALL, NodeType.AGENT_CALL, NodeType.MEMORY_SHORT_TERM, NodeType.TRANSFORM, NodeType.OUTPUT_FORMAT),
        /** 消息列表（输出/输入） */
        MESSAGES("messages", NodeType.LLM_CALL, NodeType.MEMORY_SHORT_TERM, NodeType.TRANSFORM, NodeType.OUTPUT_FORMAT),
        // ==================== RAG 增强节点专属 ====================

        /** 增强后的文档列表 */
        ENHANCED_DOCUMENTS("enhanced_documents", NodeType.RAG_ENHANCEMENT),
        /** 增强后的文档数量 */
        ENHANCED_COUNT("enhanced_count", NodeType.RAG_ENHANCEMENT),
        /** 使用的增强策略名称 */
        ENHANCEMENT_STRATEGY("enhancement_strategy", NodeType.RAG_ENHANCEMENT),
        // ==================== 工具调用节点专属 ====================

        /** 缓存命中标记 */
        CACHE_HIT("cache_hit", NodeType.TOOL_CALL),
        // ==================== 意图节点专属 ====================

        /** agentId */
        AGENT_ID("agentId"),
        /** Slot → 工具参数名的映射（从 IntentDefinition 传递） */
        PARAMETER_MAPPING("parameterMapping", NodeType.INTENT, NodeType.TOOL_CALL),
        /** Slot 默认值（从 IntentDefinition 传递） */
        SLOT_DEFAULTS("slotDefaults", NodeType.INTENT, NodeType.TOOL_CALL),
        /** Slot 定义 schema（从 IntentDefinition 传递，key 集用作必填校验） */
        SLOT_DEFINITIONS("slotDefinitions", NodeType.INTENT, NodeType.TOOL_CALL),
        // ==================== LLM 调用节点专属 ====================


        // ==================== 条件节点专属 ====================

        /** 条件表达式 */
        CONDITION_EXPRESSION("conditionExpression", NodeType.CONDITION),
        /** 条件类型 */
        CONDITION_TYPE("conditionType", NodeType.CONDITION),
        /** 真分支 */
        TRUE_BRANCH("trueBranch", NodeType.CONDITION),
        /** 默认分支 */
        DEFAULT_BRANCH("defaultBranch", NodeType.CONDITION),
        // ==================== 转换节点专属 ====================

        /** 转换类型 */
        TRANSFORM_TYPE("transformType", NodeType.TRANSFORM),
        // ==================== 记忆节点专属 ====================

        /** 会话唯一标识 */
        SESSION_ID("sessionId"),
        /** 会话历史文本 */
        CONVERSATION_HISTORY("conversationHistory", NodeType.MEMORY_SHORT_TERM),
        /** 记忆键 */
        MEMORY_KEY("memoryKey", NodeType.MEMORY_LONG_TERM),
        /** 记忆内容 */
        MEMORY_CONTENT("memoryContent", NodeType.MEMORY_LONG_TERM),
        /** 分类 */
        CATEGORY("category", NodeType.MEMORY_LONG_TERM),
        /** 重要度分数 */
        IMPORTANCE("importance", NodeType.MEMORY_LONG_TERM),
        // ==================== Agent 调用节点专属 ====================

        /** 目标 Agent ID */
        TARGET_AGENT_ID("targetAgentId", NodeType.AGENT_CALL),
        /** 目标版本号 */
        TARGET_VERSION("targetVersion", NodeType.AGENT_CALL),
        /** 版本号 */
        VERSION("version", NodeType.AGENT_CALL),
        /** 错误信息 */
        ERROR("error"),

        // ==================== RAG 增强节点专属 ====================

        /** 添加上下文标记 */
        ADD_CONTEXT("addContext", NodeType.RAG_ENHANCEMENT),
        /** 上下文窗口大小 */
        CONTEXT_WINDOW_SIZE("contextWindowSize", NodeType.RAG_ENHANCEMENT),
        /** 最大长度 */
        MAX_LENGTH("maxLength", NodeType.RAG_ENHANCEMENT),
        // ==================== 共享键 ====================

        /** 节点默认处理状态标识（BaseNode 默认处理结果） */
        STATUS("status"),

        // ==================== 框架内部键（字符串保持不变，供运行时/检查点使用） ====================

        /** 图状态中的可信操作主体（NodeActorContext.KEY 的唯一来源） */
        KNOWLEDGE_ACCESS_CONTEXT("__knowledgeAccessContext"),
        /** 嵌套 Agent 调用链（防循环 / 层数） */
        AGENT_CALL_CHAIN("__agentCallChain"),
        /** 运行时执行记录 ID */
        AI_RUN_ID("__aiRunId"),
        /** 运行时执行记录对象（当前无写入方，保留读取以防外部调用方传入） */
        AI_RUN("_aiRun"),
        /** 工具审批单 ID（当前无写入方，保留读取以防外部调用方传入） */
        TOOL_APPROVAL_ID("_toolApprovalId"),
        /** 调用方应用 ID */
        APP_ID("__appId"),
        /** 调用方应用版本 ID */
        APP_VERSION_ID("__appVersionId"),
        /** 会话 ID */
        CONVERSATION_ID("__conversationId"),
        /** 检查点信封：格式标记 */
        CHECKPOINT_FORMAT("__agentCheckpointFormat"),
        /** 检查点信封：下一节点 ID */
        CHECKPOINT_NEXT_NODE_ID("nextNodeId"),
        /** 检查点信封：状态 */
        CHECKPOINT_STATE("state"),
        /** 检查点信封：Long 类型提示 */
        CHECKPOINT_TYPE_HINTS("typeHints"),
        /** 待审批工具调用的审批单 ID（存于检查点待处理状态） */
        APPROVAL_ID("agentApprovalId");



        /**
         * 键，表示当前对象中的对应属性。
         */
        private final String key;

        /**
         * 归属：读写该键的节点类型（*Fields 声明的输入/输出并集，按实际节点代码修正漂移后迁移至此）。
         * 空集表示无特定归属：共享键（图内交接语言，由调用方或框架写入）或框架内部键（下划线开头，
         * 仅运行时机制使用）；教育键已移出本枚举，见 education-contract 的 EduFieldKey。
         */
        private final Set<NodeType> owners;

        FieldKey(String key) {
            this(key, new NodeType[0]);
        }

        FieldKey(String key, NodeType... owners) {
            this.key = key;
            this.owners = owners == null ? Set.of() : Set.of(owners);
        }


        /**
         * 返回字段键在 AgentState Map 中使用的字符串。
         *
         * @return 在 AgentState Map 中实际使用的字符串键
         */
        public String key() {
            return key;
        }

        /** 归属：读写该键的节点类型；空集表示无特定归属（共享键或框架内部键）。 */
        public Set<NodeType> owners() {
            return owners;
        }

        /** 该键是否归属于指定节点类型（归属为空时不属于任何节点）。 */
        public boolean ownedBy(NodeType nodeType) {
            return nodeType != null && owners.contains(nodeType);
        }

        /**
         * 归属于指定节点类型的所有键（派生自归属属性，替代已删除的 forType/inputFields/outputFields）。
         *
         * @param nodeType 节点类型
         * @return 该节点类型归属的键集合；入参为 {@code null} 时返回空集合
         */
        public static Set<FieldKey> keysOwnedBy(NodeType nodeType) {
            if (nodeType == null) {
                return Set.of();
            }
            Set<FieldKey> result = new LinkedHashSet<>();
            for (FieldKey fk : values()) {
                if (fk.owners.contains(nodeType)) {
                    result.add(fk);
                }
            }
            return Set.copyOf(result);
        }

        /** 字符串键到枚举值的索引 */
        private static final Map<String, FieldKey> BY_KEY = new HashMap<>();

        static {
            for (FieldKey fk : values()) {
                BY_KEY.put(fk.key, fk);
            }
        }

        /** 根据字符串键查找对应的枚举值 */
        public static FieldKey fromKey(String key) {
            return key == null ? null : BY_KEY.get(key);
        }

    }

}
