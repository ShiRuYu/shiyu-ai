package com.shiyu.ai.agent.implementation.node.memory;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.implementation.node.*;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.memory.contract.api.MemoryQueryPort;
import com.shiyu.ai.memory.contract.model.*;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.*;

/**
 * 长期记忆检索节点：按查询在语义、时间、因果、实体四类图上检索当前用户的
 * 记忆路径（最大深度 2、token 预算 2000，topK 作为最大节点数），把命中记忆的 id、内容、分数、来源与关系
 * 写入输出，并拼出供下游提示词直接使用的记忆上下文文本。tenantId/userId
 * 缺失或 userId 非正时返回失败；异常收敛为失败输出，不向上抛。
 */
@Setter
@Getter
@Slf4j
public class MemoryRetrievalNode extends BaseNode {
    /** 节点配置，主要是默认返回条数 topK。 */
    private MemoryRetrievalConfig config;
    /** 记忆查询端口，执行时用它按查询检索记忆路径。 */
    private final MemoryQueryPort memoryService;

    private MemoryRetrievalNode(MemoryRetrievalConfig config, MemoryQueryPort service) {
        super(config != null ? config : new MemoryRetrievalConfig());
        this.config = config != null ? config : new MemoryRetrievalConfig();
        this.config.setNodeType(NodeType.MEMORY_RETRIEVAL);
        this.memoryService = service;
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
     * MemoryRetrievalNode 构建器：收集配置与记忆查询端口，{@link #build()} 时校验端口非空。
     */
    public static class Builder {
        /** 待注入的节点配置，可为 null（构造节点时补默认配置）。 */
        private MemoryRetrievalConfig config;
        /** 待注入的记忆查询端口，构建时必填。 */
        private MemoryQueryPort memoryService;

        /**
         * 设置节点配置。
         *
         * @param c 含默认 topK 等配置；为 null 时节点用默认配置
         * @return 本构建器，便于链式调用
         */
        public Builder config(MemoryRetrievalConfig c) {
            config = c;
            return this;
        }

        /**
         * 设置记忆查询端口。
         *
         * @param s 按查询检索记忆路径的端口，必填
         * @return 本构建器，便于链式调用
         */
        public Builder memoryService(MemoryQueryPort s) {
            memoryService = s;
            return this;
        }

        /**
         * 构建节点；memoryService 未设置时抛 {@link IllegalStateException}。
         *
         * @return 新建的 MemoryRetrievalNode
         */
        public MemoryRetrievalNode build() {
            if (memoryService == null)
                throw new IllegalStateException("memory service is required");
            return new MemoryRetrievalNode(config, memoryService);
        }
    }

    /**
     * 按查询检索当前用户的长期记忆：先校验 tenantId/userId，topK 取输入值、
     * 缺省用配置值（配置也未设时 5）；在语义/时间/因果/实体四类图上检索后，
     * 输出记忆列表（id、content、score、sourceType、sourceId、relations）、
     * 条数，以及各条内容以换行拼接的记忆上下文。异常收敛为失败输出，不向上抛。
     *
     * @param input 节点输入，含 query、tenantId、userId 与可选 topK
     * @return 成功时含 MEMORIES、MEMORY_COUNT 与 MEMORY_CONTEXT 的输出
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) {
        String query = input.getParameter(FieldKey.QUERY, "");
        Long tenantId = input.getParameter(FieldKey.TENANT_ID, null);
        Long userId = input.getParameter(FieldKey.USER_ID, null);
        int topK =
                input.getParameter(FieldKey.TOP_K, config.getTopK() == null ? 5 : config.getTopK());
        NodeOutput output = new NodeOutput();
        try {
            if (tenantId == null || userId == null || userId <= 0)
                throw new IllegalArgumentException("tenantId and userId are required");
            List<MemoryPath> paths =
                    memoryService.retrieve(
                            new MemoryQuery(
                                    new TenantId(tenantId),
                                    "agent",
                                    "USER",
                                    String.valueOf(userId),
                                    query,
                                    Set.of(
                                            GraphType.SEMANTIC,
                                            GraphType.TEMPORAL,
                                            GraphType.CAUSAL,
                                            GraphType.ENTITY),
                                    null,
                                    null,
                                    2,
                                    topK,
                                    2000));
            List<Map<String, Object>> memories =
                    paths.stream()
                            .map(
                                    p -> {
                                        Map<String, Object> m = new LinkedHashMap<>();
                                        m.put("id", p.event().id());
                                        m.put("content", p.event().content());
                                        m.put("score", p.score());
                                        m.put("sourceType", p.event().sourceType());
                                        m.put("sourceId", p.event().sourceId());
                                        m.put("relations", p.edges());
                                        return m;
                                    })
                            .toList();
            output.setSuccess(true);
            output.setMsg("memory retrieval completed");
            output.addData(FieldKey.MEMORIES, memories);
            output.addData(FieldKey.MEMORY_COUNT, memories.size());
            output.addData(
                    FieldKey.MEMORY_CONTEXT,
                    memories.stream()
                            .map(m -> String.valueOf(m.get("content")))
                            .reduce("", (a, b) -> a.isBlank() ? b : a + "\n" + b));
            return output;
        } catch (Exception e) {
            log.error("memory retrieval failed", e);
            output.setSuccess(false);
            output.setMsg("记忆检索失败，请稍后重试");
            return output;
        }
    }

    /**
     * 声明本节点需要的输入：上游传入的 tenantId、userId，API 必填的 query，
     * 以及配置项 topK。
     *
     * @return 输入参数声明列表，供图校验与参数组装使用
     */
    @Override
    public List<NodeInputParam> getRequiredInputs() {
        return List.of(
                NodeInputParam.previous("tenantId", "number", "tenant scope"),
                NodeInputParam.previous("userId", "number", "user scope"),
                NodeInputParam.apiRequired("query", "string", "query"),
                NodeInputParam.config("topK", "number", "maximum results"));
    }
}
