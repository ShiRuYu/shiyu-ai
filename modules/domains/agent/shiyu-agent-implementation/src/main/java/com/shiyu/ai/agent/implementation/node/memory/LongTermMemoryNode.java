package com.shiyu.ai.agent.implementation.node.memory;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.memory.contract.api.MemoryIngestionPort;
import com.shiyu.ai.memory.contract.model.ConfirmationPolicy;
import com.shiyu.ai.memory.contract.model.IngestMemoryCommand;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;

/**
 * 长期记忆写入节点：把输入中的记忆内容经 {@link MemoryIngestionPort} 摄取为
 * 用户的长期记忆（置信度固定 0.8、确认策略 REQUIRED，即需确认后才生效）。
 * 内容为空或重要度低于配置阈值（缺省 0.5）时跳过写入但仍返回成功；
 * tenantId/userId 缺失或 userId 非正时返回失败。异常收敛为失败输出，不向上抛。
 */
@Setter
@Getter
@Slf4j
public class LongTermMemoryNode extends BaseNode {

    /** 节点配置，主要是最低重要度阈值 minImportanceScore。 */
    private LongTermMemoryConfig config;

    /** 记忆摄取端口，执行时用它把内容写入长期记忆。 */
    private final MemoryIngestionPort memoryService;

    private LongTermMemoryNode(LongTermMemoryConfig config, MemoryIngestionPort memoryService) {
        super(config != null ? config : new LongTermMemoryConfig());
        this.config = config != null ? config : new LongTermMemoryConfig();
        this.config.setNodeType(NodeType.MEMORY_LONG_TERM);
        this.memoryService = memoryService;
    }

    /**
     * 创建节点构建器。
     *
     * @return 新的 Builder，须设置 memoryService 后才能 build
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * LongTermMemoryNode 构建器：收集配置与记忆摄取端口，{@link #build()} 时校验端口非空。
     */
    public static class Builder {
        /** 待注入的节点配置，可为 null（构造节点时补默认配置）。 */
        private LongTermMemoryConfig config;
        /** 待注入的记忆摄取端口，构建时必填。 */
        private MemoryIngestionPort memoryService;

        /**
         * 设置节点配置。
         *
         * @param config 含最低重要度阈值等配置；为 null 时节点用默认配置
         * @return 本构建器，便于链式调用
         */
        public Builder config(LongTermMemoryConfig config) {
            this.config = config;
            return this;
        }

        /**
         * 设置记忆摄取端口。
         *
         * @param memoryService 把记忆内容摄取进长期记忆的端口，必填
         * @return 本构建器，便于链式调用
         */
        public Builder memoryService(MemoryIngestionPort memoryService) {
            this.memoryService = memoryService;
            return this;
        }

        /**
         * 构建节点；memoryService 未设置时抛 {@link IllegalStateException}。
         *
         * @return 新建的 LongTermMemoryNode
         */
        public LongTermMemoryNode build() {
            if (memoryService == null) {
                throw new IllegalStateException("创建 LongTermMemoryNode 失败: memoryService 不能为空");
            }
            return new LongTermMemoryNode(config, memoryService);
        }
    }

    /**
     * 写入一条长期记忆：内容为空、或重要度（输入 importance，缺省 0.5）低于配置
     * 阈值（缺省 0.5）时跳过并返回成功；否则校验 tenantId/userId 后，以分类
     * （缺省 general）、会话与 agentId/memoryKey 元数据摄取，置信度固定 0.8、
     * 确认策略 REQUIRED。校验或摄取异常收敛为失败输出，不向上抛。
     *
     * @param input 节点输入，含 tenantId、userId、sessionId、agentId、memoryKey、
     *              memoryContent、category 与 importance
     * @return 成功（含跳过）时为成功输出，实际写入时另带 MEMORY_KEY 与 IMPORTANCE
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("执行长期记忆节点: {}", config.getNodeName());

        try {
            Long userId = input.getParameter(FieldKey.USER_ID, null);
            Long tenantId = input.getParameter(FieldKey.TENANT_ID, null);
            String agentId = input.getParameter(FieldKey.AGENT_ID, "");
            String sessionId = input.getParameter(FieldKey.SESSION_ID, "");

            String memoryKey = input.getParameter(FieldKey.MEMORY_KEY, "");
            String memoryContent = input.getParameter(FieldKey.MEMORY_CONTENT, "");
            String category = input.getParameter(FieldKey.CATEGORY, "general");
            double minImportance =
                    config.getMinImportanceScore() != null ? config.getMinImportanceScore() : 0.5;
            double importance = input.getParameter(FieldKey.IMPORTANCE, 0.5);

            if (memoryContent == null || memoryContent.isBlank()) {
                log.warn("长期记忆内容为空，跳过存储");
                NodeOutput output = new NodeOutput();
                output.setSuccess(true);
                output.setMsg("长期记忆节点跳过: 内容为空");
                return output;
            }

            if (importance < minImportance) {
                log.info("记忆重要度 {} 低于阈值 {}, 跳过存储", importance, minImportance);
                NodeOutput output = new NodeOutput();
                output.setSuccess(true);
                output.setMsg("长期记忆节点跳过: 重要度不足");
                return output;
            }

            if (tenantId == null || userId == null || userId <= 0)
                throw new IllegalArgumentException("tenantId and userId are required");
            memoryService.ingest(
                    new IngestMemoryCommand(
                            new TenantId(tenantId),
                            "agent",
                            "USER",
                            String.valueOf(userId),
                            category,
                            memoryContent,
                            java.time.Instant.now(),
                            "AGENT_EXECUTION",
                            sessionId,
                            Map.of("agentId", agentId, "memoryKey", memoryKey),
                            0.8,
                            importance,
                            ConfirmationPolicy.REQUIRED));

            NodeOutput output = new NodeOutput();
            output.setSuccess(true);
            output.setMsg("长期记忆节点执行成功");
            output.addData(FieldKey.MEMORY_KEY, memoryKey);
            output.addData(FieldKey.IMPORTANCE, importance);

            log.info("长期记忆已保存: category={}, importance={}", category, importance);
            return output;

        } catch (Exception e) {
            log.error("长期记忆节点执行失败", e);
            NodeOutput output = new NodeOutput();
            output.setSuccess(false);
            output.setMsg("长期记忆节点执行失败，请稍后重试");
            return output;
        }
    }

    /**
     * 声明本节点需要的输入：上游传入的 tenantId、userId、sessionId，
     * 以及配置项 memoryKey、category、importance。
     *
     * @return 输入参数声明列表，供图校验与参数组装使用
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.previous("tenantId", "number", "租户 ID"),
                NodeInputParam.previous("userId", "number", "用户 ID"),
                NodeInputParam.previous("sessionId", "string", "会话 ID"),
                NodeInputParam.config("memoryKey", "string", "记忆键"),
                NodeInputParam.config("category", "string", "记忆分类"),
                NodeInputParam.config("importance", "number", "重要度（0-1）"));
    }
}
