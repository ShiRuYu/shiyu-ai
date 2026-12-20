package com.shiyu.ai.knowledge.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.web.response.KnowledgeAuditResponse;

/**
 * 知识域审计契约：记录空间内文档、空间等资源的变更动作，并按租户分页查询审计日志。
 */
public interface KnowledgeAuditService {

    /**
     * 写入一条审计日志：detail 序列化为 JSON 保存；操作者上下文缺少租户或用户时抛业务异常。
     *
     * @param actor 操作者上下文，提供租户标识
     * @param spaceId 知识空间标识，审计动作发生的空间，可为空
     * @param resourceType 资源类型代码，如 DOCUMENT、SPACE
     * @param resourceId 资源标识
     * @param action 动作代码，如 CREATE、PUBLISH、DELETE
     * @param detail 动作详情对象，序列化为 JSON 入库，为空时不存详情
     */
    void record(
            ActorContext actor,
            Long spaceId,
            String resourceType,
            Long resourceId,
            String action,
            Object detail);

    /**
     * 分页查询当前租户的审计日志，可按空间过滤。
     *
     * @param actor 操作者上下文，限定查询租户
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param spaceId 知识空间标识过滤条件，为空时查全租户
     * @return 当前页审计日志与总条数
     */
    PageData<KnowledgeAuditResponse> page(
            ActorContext actor, int pageNum, int pageSize, Long spaceId);
}
