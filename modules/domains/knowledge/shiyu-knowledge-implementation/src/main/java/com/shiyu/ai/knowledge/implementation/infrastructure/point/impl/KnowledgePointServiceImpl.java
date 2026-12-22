package com.shiyu.ai.knowledge.implementation.infrastructure.point.impl;

import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceRole;
import com.shiyu.ai.knowledge.implementation.infrastructure.point.KnowledgePointService.CreatePointRequest;
import com.shiyu.ai.knowledge.implementation.infrastructure.point.KnowledgePointService.PointView;
import com.shiyu.ai.knowledge.implementation.infrastructure.point.KnowledgePointService.UpdatePointRequest;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.api.KnowledgePointPort;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentRelationService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeRelationService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.application.service.graph.KnowledgeGraph;
import com.shiyu.ai.knowledge.implementation.domain.GraphNode;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeSpaceRepository;
import com.shiyu.ai.knowledge.implementation.infrastructure.point.KnowledgePointService;
import com.shiyu.ai.knowledge.implementation.web.response.KnowledgeGraphResponse;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 知识点服务实现：以知识点仓储落库、空间服务做权限校验（读需查看、写需编辑）；
 * 新建后登记知识图节点，删除时级联清除关系边与文档关联；另提供学生辅导用的
 * 已发布教育空间知识点清单（租户级访问的教育空间内全部知识点）。
 */
@Service
@RequiredArgsConstructor
public class KnowledgePointServiceImpl implements KnowledgePointService, KnowledgePointPort {

    /** 空间元数据，用于将学生辅导限定在租户已发布的教育空间内。 */
    private final KnowledgeSpaceRepository enterpriseRepository;

    /**
     * 知识点仓储：分页、按标识查询、编码唯一性校验与增删改落库。
     */
    private final KnowledgeRepository repository;
    /**
     * 空间服务：校验操作者的空间查看/编辑权限。
     */
    private final KnowledgeSpaceService spaceService;
    /**
     * 知识图：新建时登记节点、删除时移除节点（均以失效缓存实现）。
     */
    private final KnowledgeGraph knowledgeGraph;
    /**
     * 关系服务：图谱视图取前置/后续/关联邻居，删除时清除全部关系边。
     */
    private final KnowledgeRelationService relationService;
    /**
     * 文档关联服务：删除知识点时清空其文档关联。
     */
    private final KnowledgeDocumentRelationService documentRelationService;

    /**
     * 校验操作者可查看该空间后分页查询知识点，页大小上限截断为 100，结果逐条转视图。
     *
     * @param actor 操作者上下文，为 {@code null} 时抛业务异常
     * @param spaceId 知识空间标识
     * @param pageNum 页码
     * @param pageSize 每页条数，超过 100 按 100 计
     * @param keyword 关键词过滤，可为空
     * @param category 分类过滤，可为空
     * @return 当前页知识点视图与总条数
     */
    @Override
    public PageData<PointView> page(
            ActorContext actor,
            Long spaceId,
            int pageNum,
            int pageSize,
            String keyword,
            String category) {
        requireActor(actor);
        spaceService.requireAccess(spaceId, KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        PageData<KnowledgeBO> page =
                repository.pageBySpace(
                        actor.tenantId(),
                        spaceId,
                        PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize),
                        keyword,
                        category);
        return new PageData<>(page.getItems().stream().map(this::toView).toList(), page.getTotal());
    }

    /**
     * 按标识取知识点并校验其空间查看权限后转视图；知识点不存在或无所属空间时抛业务异常。
     *
     * @param actor 操作者上下文，为 {@code null} 时抛业务异常
     * @param pointId 知识点标识
     * @return 知识点视图
     */
    @Override
    public PointView get(ActorContext actor, Long pointId) {
        KnowledgeBO point = requirePoint(actor, pointId);
        spaceService.requireAccess(
                point.getSpaceId(), KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        return toView(point);
    }

    /**
     * 复用详情查询（含权限校验），再转成契约响应形态，邻居列表置空。
     *
     * @param actor 操作者上下文，为 {@code null} 时抛业务异常
     * @param pointId 知识点标识
     * @return 知识点契约响应
     */
    @Override
    public KnowledgeResponse getResponse(ActorContext actor, Long pointId) {
        PointView point = get(actor, pointId);
        return toKnowledgeResponse(point);
    }

    @Override
    public java.util.List<KnowledgeResponse> listStudentEducationPoints(ActorContext actor) {
        requireActor(actor);
        java.util.Set<Long> visibleSpaces = enterpriseRepository
                .findActiveSpacesByTenant(actor.tenantId()).stream()
                .filter(space -> "EDUCATION".equals(space.getDomainCode()))
                .filter(space -> "TENANT".equals(space.getAccessMode()))
                .map(com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceBO::getId)
                .collect(java.util.stream.Collectors.toSet());
        return repository.findAll(actor.tenantId()).stream()
                .filter(point -> visibleSpaces.contains(point.getSpaceId()))
                .map(point -> toKnowledgeResponse(toView(point)))
                .toList();
    }

    @Override
    public KnowledgeResponse getStudentEducationPoint(ActorContext actor, Long pointId) {
        if (pointId == null || pointId <= 0) throw new ServiceException("知识点不存在");
        return listStudentEducationPoints(actor).stream()
                .filter(point -> pointId.equals(point.id()))
                .findFirst().orElseThrow(() -> new ServiceException("知识点不存在"));
    }

    /**
     * 取知识点详情（含权限校验）后，拼上关系服务给出的前置、后续与关联三组邻居。
     *
     * @param actor 操作者上下文，为 {@code null} 时抛业务异常
     * @param pointId 知识点标识
     * @return 图谱响应
     */
    @Override
    public KnowledgeGraphResponse graph(ActorContext actor, Long pointId) {
        PointView point = get(actor, pointId);
        return new KnowledgeGraphResponse(
                toKnowledgeResponse(point),
                relationService.getPrerequisites(actor, pointId),
                relationService.getSubsequent(actor, pointId),
                relationService.getRelated(actor, pointId));
    }

    /**
     * 校验空间编辑权限与空间内编码唯一后落库（状态启用、未删除，难度双写 difficulty 与
     * difficultyLevel），再向知识图登记节点；任一步失败整事务回滚。
     *
     * @param actor 操作者上下文，须有空间编辑权限
     * @param spaceId 知识空间标识
     * @param request 编码、名称、描述、难度、分类与标签
     * @return 新建知识点的视图；编码已存在时抛业务异常
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public PointView create(ActorContext actor, Long spaceId, CreatePointRequest request) {
        requireActor(actor);
        spaceService.requireAccess(spaceId, KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        if (repository.existsBySpaceAndCode(actor.tenantId(), spaceId, request.code().trim())) {
            throw new ServiceException("知识点编码已存在: " + request.code());
        }
        KnowledgeBO point = new KnowledgeBO();
        point.setSpaceId(spaceId);
        point.setTenantId(actor.tenantId().value());
        point.setCode(request.code().trim());
        point.setName(request.name().trim());
        point.setDescription(request.description());
        point.setDifficulty(request.difficultyLevel());
        point.setDifficultyLevel(request.difficultyLevel());
        point.setCategory(request.category());
        point.setTags(request.tags());
        point.setStatus(1);
        point.setDelFlag(0);
        requireWrite(repository.insert(actor.tenantId(), point), "create knowledge point");
        knowledgeGraph.addNode(
                actor.tenantId(), GraphNode.of(point.getId(), point.getName(), point.getCode()));
        return toView(point);
    }

    /**
     * 校验空间编辑权限后按非空字段更新：名称非空白才覆盖，描述/难度/分类/标签非 {@code null}
     * 才覆盖，难度双写两列；落库无行受影响时抛业务异常并回滚。
     *
     * @param actor 操作者上下文，须有知识点所属空间的编辑权限
     * @param pointId 知识点标识
     * @param request 名称、描述、难度、分类与标签（为 {@code null} 表示不改）
     * @return 更新后的知识点视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public PointView update(ActorContext actor, Long pointId, UpdatePointRequest request) {
        KnowledgeBO point = requirePoint(actor, pointId);
        spaceService.requireAccess(
                point.getSpaceId(), KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        if (request.name() != null && !request.name().isBlank()) {
            point.setName(request.name().trim());
        }
        if (request.description() != null) {
            point.setDescription(request.description());
        }
        if (request.difficultyLevel() != null) {
            point.setDifficulty(request.difficultyLevel());
            point.setDifficultyLevel(request.difficultyLevel());
        }
        if (request.category() != null) {
            point.setCategory(request.category());
        }
        if (request.tags() != null) {
            point.setTags(request.tags());
        }
        requireWrite(repository.update(actor.tenantId(), point), "update knowledge point");
        return toView(point);
    }

    /**
     * 校验空间编辑权限后依次移除知识图节点、清除全部关系边、清空文档关联，最后按标识与
     * 空间删行；删行无行受影响时抛业务异常并回滚。
     *
     * @param actor 操作者上下文，须有知识点所属空间的编辑权限
     * @param pointId 知识点标识
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(ActorContext actor, Long pointId) {
        KnowledgeBO point = requirePoint(actor, pointId);
        spaceService.requireAccess(
                point.getSpaceId(), KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        knowledgeGraph.removeNode(actor.tenantId(), pointId);
        relationService.removeAllRelations(actor, pointId);
        documentRelationService.replaceDocuments(actor, pointId, java.util.List.of());
        requireWrite(
                repository.deleteByIdAndSpace(actor.tenantId(), pointId, point.getSpaceId()),
                "delete knowledge point");
    }

    private KnowledgeBO requirePoint(ActorContext actor, Long pointId) {
        requireActor(actor);
        KnowledgeBO point = repository.findById(actor.tenantId(), pointId);
        if (point == null || point.getSpaceId() == null) {
            throw new ServiceException("知识点不存在: " + pointId);
        }
        return point;
    }

    private void requireActor(ActorContext actor) {
        if (actor == null) throw new ServiceException("当前租户或用户上下文不存在");
    }

    private void requireWrite(int rows, String operation) {
        if (rows < 1) {
            throw new ServiceException(operation + " failed: no tenant-owned row was affected");
        }
    }

    private PointView toView(KnowledgeBO point) {
        return new PointView(
                point.getId(),
                point.getSpaceId(),
                point.getCode(),
                point.getName(),
                point.getDescription(),
                point.getDifficultyLevel() != null
                        ? point.getDifficultyLevel()
                        : point.getDifficulty(),
                point.getCategory(),
                point.getTags());
    }

    private com.shiyu.ai.knowledge.contract.model.KnowledgeResponse toKnowledgeResponse(
            PointView point) {
        return new com.shiyu.ai.knowledge.contract.model.KnowledgeResponse(
                point.id(),
                point.code(),
                point.name(),
                point.description(),
                point.difficultyLevel(),
                point.category(),
                point.tags(),
                java.util.List.of(),
                java.util.List.of(),
                java.util.List.of());
    }
}
