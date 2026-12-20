package com.shiyu.ai.agent.implementation.node.rag;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.api.KnowledgeRetrievalService;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalRequest;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalResult;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RAG 检索节点：以输入 query 和知识访问上下文调用 KnowledgeRetrievalService，
 * 按节点配置限定空间、来源与召回参数，并把命中同时输出为上下文、引用，
 * 以及供增强节点消费的 documents 列表（score 优先取重排分，无重排分时取 RRF 分）。
 *
 * <p>rerankTopK 是重排后保留上限：知识检索 contract 无独立字段，启用重排时节点将其
 * 与 topK 取小折算进请求的 topK，命中、上下文与引用随之同口径截断。
 */
@Setter
@Getter
@Slf4j
public class RagRetrievalNode extends BaseNode {

    /** 节点配置，限定检索空间、来源与召回参数；为空时构造器补默认值。 */
    private RagRetrievalConfig config;
    /** 知识检索服务，构建时必填。 */
    private final KnowledgeRetrievalService retrievalService;

    private RagRetrievalNode(
            RagRetrievalConfig config, KnowledgeRetrievalService retrievalService) {
        super(config != null ? config : new RagRetrievalConfig());
        this.config = config != null ? config : new RagRetrievalConfig();
        this.config.setNodeType(NodeType.RAG_RETRIEVAL);
        this.retrievalService = retrievalService;
    }

    /**
     * 创建构建器，用于注入节点配置与知识检索服务。
     *
     * @return 新的构建器实例
     */
    public static Builder builder() {
        return new Builder();
    }

    /** RagRetrievalNode 的构建器：retrievalService 必填，config 可缺省。 */
    public static class Builder {
        private RagRetrievalConfig config;
        /** 待注入的知识检索服务，build() 时校验非空。 */
        private KnowledgeRetrievalService retrievalService;

        /**
         * 设置节点配置；传 null 时节点构造时使用默认配置。
         *
         * @param config RAG 检索节点配置，可为 null
         * @return 当前构建器，便于链式调用
         */
        public Builder config(RagRetrievalConfig config) {
            this.config = config;
            return this;
        }

        /**
         * 设置知识检索服务。
         *
         * @param retrievalService 知识检索服务，必填，build() 时校验
         * @return 当前构建器，便于链式调用
         */
        public Builder retrievalService(KnowledgeRetrievalService retrievalService) {
            this.retrievalService = retrievalService;
            return this;
        }

        /**
         * 校验知识检索服务后创建节点。
         *
         * @return RAG 检索节点实例
         * @throws IllegalStateException 未设置 retrievalService 时
         */
        public RagRetrievalNode build() {
            if (retrievalService == null) {
                throw new IllegalStateException("KnowledgeRetrievalService 不能为空");
            }
            return new RagRetrievalNode(config, retrievalService);
        }
    }

    /**
     * 按节点配置组装检索请求并调用知识检索服务。
     *
     * <p>query 为空或纯空白时直接返回失败输出；缺少知识访问上下文时抛异常，
     * 不做无身份检索。输出的成功状态透传检索结果，data 含 CONTEXT、RETRIEVAL_HITS、
     * CITATIONS、RETRIEVAL_EMPTY、DOCUMENTS 与 DOCUMENT_COUNT。
     *
     * @param input 含 query 与 KNOWLEDGE_ACCESS_CONTEXT（访问身份与权限范围）
     * @return 检索上下文、命中、引用及文档列表；query 为空时为失败输出
     * @throws IllegalStateException 输入缺少知识访问上下文时
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) {
        String query = input.getParameter(FieldKey.QUERY, "");
        if (query == null || query.isBlank()) {
            return NodeOutput.builder().success(false).msg("检索问题不能为空").build();
        }

        ActorContext context = input.getParameter(FieldKey.KNOWLEDGE_ACCESS_CONTEXT);
        if (context == null) {
            throw new IllegalStateException("knowledge access context is required");
        }

        // contract 无 rerankTopK 字段：启用重排时与 topK 取小折算进请求 topK 使其生效；
        // 候选数同时抬到不低于原 topK，保持重排前的召回池不因截断而缩小。
        int topK = config.getTopK() != null ? config.getTopK() : 5;
        int candidateTopK = config.getCandidateTopK() != null ? config.getCandidateTopK() : 20;
        boolean rerank = config.getEnableRerank() == null || config.getEnableRerank();
        Integer rerankTopK = config.getRerankTopK();
        int effectiveTopK =
                rerank && rerankTopK != null && rerankTopK > 0
                        ? Math.min(topK, rerankTopK)
                        : topK;
        KnowledgeRetrievalRequest request =
                new KnowledgeRetrievalRequest(
                        context,
                        config.getSpaceIds(),
                        config.getSourceTypes(),
                        config.getRetrievalMode(),
                        query,
                        Math.max(candidateTopK, topK),
                        effectiveTopK,
                        config.getScoreThreshold(),
                        config.getEnableRerank());
        KnowledgeRetrievalResult result = retrievalService.retrieve(request);

        NodeOutput output =
                NodeOutput.builder()
                        .success(result.success())
                        .msg(
                                result.success()
                                        ? "知识检索完成"
                                        : failureMessage(
                                                "知识检索失败，请稍后重试", result.errorMessage()))
                        .build();
        if (!result.success()) {
            log.error(
                    "知识检索失败: spaceIds={}, retrievalMode={}, errorMessage={}",
                    config.getSpaceIds(),
                    config.getRetrievalMode(),
                    result.errorMessage());
        }
        output.addData(FieldKey.CONTEXT, result.context());
        output.addData(FieldKey.RETRIEVAL_HITS, result.hits());
        output.addData(FieldKey.CITATIONS, result.citations());
        output.addData(FieldKey.RETRIEVAL_EMPTY, result.hits().isEmpty());
        output.addData(
                FieldKey.DOCUMENTS,
                result.hits().stream()
                        .map(
                                hit -> {
                                    Map<String, Object> document = new LinkedHashMap<>();
                                    document.put("spaceId", hit.spaceId());
                                    document.put("knowledgeId", hit.knowledgeId());
                                    document.put("documentId", hit.documentId());
                                    document.put("documentVersionId", hit.documentVersionId());
                                    document.put("chunkId", hit.chunkId());
                                    document.put("title", hit.title());
                                    document.put("content", hit.content());
                                    document.put("highlight", hit.highlight());
                                    document.put("pageNumber", hit.pageNumber());
                                    document.put("sectionPath", hit.sectionPath());
                                    document.put(
                                            "score",
                                            hit.rerankScore() > 0
                                                    ? hit.rerankScore()
                                                    : hit.rrfScore());
                                    return document;
                                })
                        .toList());
        output.addData(FieldKey.DOCUMENT_COUNT, result.hits().size());
        return output;
    }

    /**
     * 声明必填的检索问题及知识空间、检索模式、候选与最终数量、分数阈值、重排开关与重排保留上限等配置。
     *
     * @return 输入参数声明列表
     */
    @Override
    public List<NodeInputParam> getRequiredInputs() {
        return List.of(
                NodeInputParam.apiRequired("query", "string", "检索问题文本"),
                NodeInputParam.config("spaceIds", "array", "知识空间 ID；为空时检索所有有权限空间"),
                NodeInputParam.config("retrievalMode", "string", "KEYWORD、VECTOR 或 HYBRID"),
                NodeInputParam.config("candidateTopK", "number", "重排与截断前的候选数量"),
                NodeInputParam.config("topK", "number", "最终返回数量"),
                NodeInputParam.config("scoreThreshold", "number", "最低分数阈值"),
                NodeInputParam.config("enableRerank", "boolean", "是否对候选结果重排"),
                NodeInputParam.config(
                        "rerankTopK", "number", "重排后保留数量上限；启用重排时与 topK 取小生效"));
    }
}
