package com.shiyu.ai.memory.implementation.domain.magma.port;
import com.shiyu.ai.memory.implementation.domain.magma.model.MemoryEntity;
import com.shiyu.ai.memory.implementation.domain.magma.model.MemoryRetrievalTrace;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.memory.contract.model.*;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * MAGMA 记忆的持久化端口：事件、实体、关系边、整理任务与检索追踪的存取。
 * 所有方法都以租户为隔离边界，传入租户须与当前租户上下文一致；状态过滤
 * 规则见各方法（时序邻居与候选只看 ACTIVE、CANDIDATE，命名空间扫描排除 REVOKED）。
 */
public interface MagmaMemoryRepository {
    /**
     * 插入一条新事件，全字段落库，attributes 序列化为 JSON；标识重复时由数据库
     * 唯一约束报错，不做覆盖。
     *
     * @param event 待插入事件，其 tenantId 须与当前租户上下文一致
     */
    void insertEvent(MemoryEvent event);

    /**
     * 按租户与标识查单条事件，不限状态：已撤销、被取代的事件也能查到，
     * 供治理操作校验。
     *
     * @param tenantId 事件所属租户
     * @param eventId 事件标识
     * @return 事件；不存在或不属于该租户时为空
     */
    Optional<MemoryEvent> findEvent(TenantId tenantId, String eventId);

    /**
     * 查某主体在命名空间内最新一条 ACTIVE 或 CANDIDATE 事件，
     * 按发生时间、创建时间倒序取第一条。
     *
     * @param tenantId 事件所属租户
     * @param namespace 记忆命名空间
     * @param subjectType 主体类型
     * @param subjectId 主体标识
     * @return 最新事件；无符合状态的事件时为空
     */
    Optional<MemoryEvent> findLatestEvent(
            TenantId tenantId, String namespace, String subjectType, String subjectId);

    /**
     * 查发生时间不晚于 occurredAt 的最近一条 ACTIVE 或 CANDIDATE 事件
     * （同租户、同命名空间、同主体），供新事件连时序边；含与 occurredAt 相等者。
     *
     * @param tenantId 事件所属租户
     * @param namespace 记忆命名空间
     * @param subjectType 主体类型
     * @param subjectId 主体标识
     * @param occurredAt 时间上界（含）
     * @return 前驱事件；无则为空
     */
    Optional<MemoryEvent> findPreviousEvent(
            TenantId tenantId,
            String namespace,
            String subjectType,
            String subjectId,
            Instant occurredAt);

    /**
     * 查发生时间严格晚于 occurredAt 的最早一条 ACTIVE 或 CANDIDATE 事件
     * （同租户、同命名空间、同主体），供新事件连时序边。
     *
     * @param tenantId 事件所属租户
     * @param namespace 记忆命名空间
     * @param subjectType 主体类型
     * @param subjectId 主体标识
     * @param occurredAt 时间下界（不含）
     * @return 后继事件；无则为空
     */
    Optional<MemoryEvent> findNextEvent(
            TenantId tenantId,
            String namespace,
            String subjectType,
            String subjectId,
            Instant occurredAt);

    /**
     * 按发生时间倒序取某主体最近的 ACTIVE 或 CANDIDATE 事件。
     *
     * @param tenantId 事件所属租户
     * @param namespace 记忆命名空间
     * @param subjectType 主体类型
     * @param subjectId 主体标识
     * @param limit 最多返回条数，归一化到 1~200
     * @return 事件列表，发生时间倒序；无则为空列表
     */
    List<MemoryEvent> findCandidates(
            TenantId tenantId, String namespace, String subjectType, String subjectId, int limit);

    /**
     * 按发生时间正序扫描命名空间内的事件，排除 REVOKED；CANDIDATE、SUPERSEDED
     * 也会返回，调用方再按状态过滤。供关键词召回扫描。
     *
     * @param tenantId 事件所属租户
     * @param namespace 记忆命名空间
     * @param limit 最多返回条数，归一化到 1~100000
     * @return 事件列表，发生时间正序；无则为空列表
     */
    List<MemoryEvent> findByNamespace(TenantId tenantId, String namespace, int limit);

    /**
     * 状态机 CAS 转移：仅当事件当前状态属于 expectedStatuses 时才置为 newStatus
     * 并刷新更新时间，条件与写入在同一条 UPDATE 内原子完成。
     * 并发转移只有一个能成功，终态（SUPERSEDED、REVOKED）无法被复活。
     *
     * @param tenantId 事件所属租户
     * @param eventId 事件标识
     * @param expectedStatuses 允许转移的前置状态集合，非空
     * @param newStatus 转移后的状态
     * @return 是否转移成功；当前状态不在前置集合内或事件不存在时为 false
     */
    boolean transitionEventStatus(
            TenantId tenantId,
            String eventId,
            Collection<MemoryEventStatus> expectedStatuses,
            MemoryEventStatus newStatus);

    /**
     * 停用以该节点为源或目标的全部关系边（active 置 false，不物理删除），
     * 事件撤销或被取代时调用。
     *
     * @param tenantId 边所属租户
     * @param nodeId 节点标识（事件或实体标识）
     */
    void deactivateEdgesForNode(TenantId tenantId, String nodeId);

    /**
     * 按（租户、实体类型、外部引用）唯一键插入或更新实体；冲突时覆盖标识、
     * 展示名、归一化名、属性与启用标记。
     *
     * @param entity 待写入实体，attributes 序列化为 JSON
     */
    void upsertEntity(MemoryEntity entity);

    /**
     * 插入一条关系边，不查重；避免重复边由调用方先查 {@link #findEdges} 保证。
     *
     * @param edge 待插入的关系边
     */
    void insertEdge(MemoryEdge edge);

    /**
     * 查某节点在指定图类型下的启用边，源或目标为该节点均算，
     * 按置信度倒序返回。
     *
     * @param tenantId 边所属租户
     * @param nodeId 节点标识（事件或实体标识）
     * @param graphType 图类型（TEMPORAL、SEMANTIC、CAUSAL、ENTITY）
     * @param limit 最多返回边数，归一化到 1~200
     * @return 启用中的关系边；无则为空列表
     */
    List<MemoryEdge> findEdges(TenantId tenantId, String nodeId, GraphType graphType, int limit);

    /**
     * 为事件入队一条待处理的整理任务（PENDING、尝试次数 0、立即可执行），
     * 由后台 worker 异步补建实体、语义与因果边。
     *
     * @param tenantId 事件所属租户
     * @param eventId 待整理事件标识
     */
    void enqueueConsolidation(TenantId tenantId, String eventId);

    /**
     * 落一条检索追踪：查询文本、锚点事件、图权重、关系路径，以及被过滤与
     * 最终返回的事件标识，集合字段序列化为 JSON。
     *
     * @param trace 待记录的检索追踪
     */
    void recordRetrievalTrace(MemoryRetrievalTrace trace);

    /**
     * 按租户与标识查检索追踪。
     *
     * @param tenantId 追踪所属租户
     * @param traceId 追踪标识
     * @return 追踪记录；不存在或不属于该租户时为空
     */
    Optional<MemoryRetrievalTrace> findRetrievalTrace(TenantId tenantId, String traceId);
}
