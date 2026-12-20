package com.shiyu.ai.memory.implementation.domain.magma.port;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.memory.contract.model.*;

import java.util.List;

/**
 * 记忆事件的语义向量索引端口：写入时建向量，检索时做语义召回。索引是派生
 * 数据，事件表才是事实来源；嵌入服务不可用或存量向量与当前嵌入配置不兼容时
 * 抛 MemorySemanticIndexUnavailableException 明确报错，不静默降级。
 */
public interface MemorySemanticIndex {
    /**
     * 为事件建向量或按事件标识覆盖已有向量，事件内容为向量化文本，租户、
     * 命名空间、主体与状态随向量元数据保存供检索过滤。
     *
     * @param event 待索引事件
     */
    void upsert(MemoryEvent event);

    /**
     * 按查询文本语义召回最相近的 ACTIVE 事件：先按租户、命名空间、主体与状态
     * 过滤向量候选，再回事件表核对源事件，返回无边的锚点路径（分数为相似度）。
     *
     * @param query 检索条件，取其租户、命名空间、主体与查询文本
     * @param limit 最多返回条数；为 0 时直接返回空列表
     * @return 语义相近的锚点路径；无命中时为空列表
     */
    List<MemoryPath> search(MemoryQuery query, int limit);

    /**
     * 按事件标识删除向量；标识不存在时无操作。事件标识全局唯一，故不带租户参数。
     *
     * @param eventId 待删除向量的事件标识
     */
    void delete(String eventId);

    /**
     * 以事件表为准重建某租户某命名空间的向量：ACTIVE、CANDIDATE 事件重新
     * 向量化，已撤销、被取代或已不存在事件的残留向量删除。
     *
     * @param tenantId 要重建的租户
     * @param namespace 要重建的命名空间
     */
    void rebuild(TenantId tenantId, String namespace);
}
