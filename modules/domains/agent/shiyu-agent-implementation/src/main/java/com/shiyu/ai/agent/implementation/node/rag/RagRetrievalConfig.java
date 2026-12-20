package com.shiyu.ai.agent.implementation.node.rag;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.knowledge.contract.model.KnowledgeSourceType;
import com.shiyu.ai.knowledge.contract.model.RetrievalMode;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;
import java.util.Set;

/**
 * RAG 检索节点配置：限定知识空间与来源类型，指定检索模式、
 * 候选与最终返回数量、分数阈值及是否重排；
 * 节点执行时逐项组装为 KnowledgeRetrievalRequest。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class RagRetrievalConfig extends NodeConfig {

    /** 限定检索的知识空间 ID；为空时检索当前身份有权限的全部空间。 */
    @Builder.Default private List<Long> spaceIds = List.of();

    /** 允许检索的来源类型，默认文档与知识条目。 */

    @Builder.Default
    private Set<KnowledgeSourceType> sourceTypes =
            Set.of(KnowledgeSourceType.DOCUMENT, KnowledgeSourceType.KNOWLEDGE_ENTRY);

    /** 检索模式（关键词、向量或混合），默认 HYBRID。 */
    @Builder.Default private RetrievalMode retrievalMode = RetrievalMode.HYBRID;

    /** 重排与截断前的候选数量，默认 20。 */
    @Builder.Default private Integer candidateTopK = 20;

    /** 最终返回的命中数量，默认 5。 */
    @Builder.Default private Integer topK = 5;

    /** 命中最低分数阈值，默认 0。 */
    @Builder.Default private Double scoreThreshold = 0D;

    /** 是否对候选结果重排，默认 true。 */
    @Builder.Default private Boolean enableRerank = true;

    /**
     * 重排后保留数量上限，默认 5。知识检索 contract 无独立 rerankTopK 字段，
     * 节点在启用重排时将其与 topK 取小后作为请求的 topK 传入；关闭重排、
     * 或本值为 null/非正数时不截断，最终数量只由 topK 决定。
     */
    @Builder.Default private Integer rerankTopK = 5;
}
