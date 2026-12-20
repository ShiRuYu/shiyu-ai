package com.shiyu.ai.knowledge.contract.api;

import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;

import java.util.List;

/**
 * 跨域只读获取知识点直接前置知识（PRE 关系指向的知识点）的端口。
 */
public interface KnowledgeRelationPort {

    /**
     * 查询指定知识点的前置知识。
     *
     * @param actor 提供租户隔离，并校验该知识点所在空间的查看权限
     * @param knowledgeId 知识点 ID
     * @return 前置知识响应列表
     */
    List<KnowledgeResponse> getPrerequisites(ActorContext actor, Long knowledgeId);
}
