package com.shiyu.ai.knowledge.implementation.web.response;

import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;
import java.util.List;



/**
 * 知识点图谱视图：中心节点及其前置、后继与相关节点，供前端绘制关系图。
 *
 * @param node 中心知识点
 * @param parentNodes 直接前置知识点列表
 * @param childNodes 直接后继知识点列表
 * @param relatedNodes 相关知识点列表（非上下级关系）
 */
public record KnowledgeGraphResponse(
        KnowledgeResponse node,
        List<KnowledgeResponse> parentNodes,
        List<KnowledgeResponse> childNodes,
        List<KnowledgeResponse> relatedNodes) {}
