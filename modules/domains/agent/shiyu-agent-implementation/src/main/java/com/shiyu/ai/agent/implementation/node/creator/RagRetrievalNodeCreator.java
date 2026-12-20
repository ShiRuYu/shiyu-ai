package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.rag.RagRetrievalConfig;
import com.shiyu.ai.agent.implementation.node.rag.RagRetrievalNode;
import com.shiyu.ai.knowledge.contract.api.KnowledgeRetrievalService;

import org.springframework.stereotype.Component;

/**
 * RAG 检索节点（{@link NodeType#RAG_RETRIEVAL}）的工厂：把图配置与注入的知识检索服务
 * 组装成 {@link RagRetrievalNode}，供节点注册表按类型创建实例。
 */
@Component
public class RagRetrievalNodeCreator implements NodeCreator {
    /** 知识检索服务，创建节点时透传给 RagRetrievalNode 按查询召回知识片段。 */
    private final KnowledgeRetrievalService retrievalService;

    /**
     * 注入知识检索服务。
     *
     * @param retrievalService 知识库检索服务，节点执行时用它召回与查询匹配的片段
     */
    public RagRetrievalNodeCreator(KnowledgeRetrievalService retrievalService) {
        this.retrievalService = retrievalService;
    }

    /**
     * 返回本工厂负责的节点类型。
     *
     * @return 恒为 {@link NodeType#RAG_RETRIEVAL}
     */
    @Override
    public NodeType getType() {
        return NodeType.RAG_RETRIEVAL;
    }

    /**
     * 将通用配置强转为 {@link RagRetrievalConfig}，连同检索服务构建节点；
     * 配置类型不符时抛 {@link ClassCastException}。
     *
     * @param config 图中该节点的配置，须为 RagRetrievalConfig
     * @return 新建的 RagRetrievalNode
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return RagRetrievalNode.builder()
                .config((RagRetrievalConfig) config)
                .retrievalService(retrievalService)
                .build();
    }
}
