package com.shiyu.ai.knowledge.implementation.application.service;

import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentRelationService.DocumentRelationRequest;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentRelationService.DocumentRelationView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentRelationService.DocumentSummary;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceRole;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentRelationService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.domain.DocumentRelationType;
import com.shiyu.ai.knowledge.implementation.domain.KnowledgeDocRelationType;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocRelationBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentRelationBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocRelationRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRelationRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 文档关联实现：维护知识点—文档绑定与文档—文档有向关系，写操作事务内全量替换，两端同空间（文档间关系
 * 另须同租户）才允许关联，读需 VIEWER、写需 EDITOR。
 */
@Service
@RequiredArgsConstructor
public class KnowledgeDocumentRelationServiceImpl implements KnowledgeDocumentRelationService {

    /**
     * 知识点仓储，定位知识点及其所属空间。
     */
    private final KnowledgeRepository knowledgeRepository;
    /**
     * 文档仓储，定位文档并校验同空间。
     */
    private final KnowledgeDocumentRepository documentRepository;
    /**
     * 知识点—文档绑定仓储。
     */
    private final KnowledgeDocRelationRepository relationRepository;
    /**
     * 文档—文档关系仓储。
     */
    private final KnowledgeDocumentRelationRepository documentRelationRepository;
    /**
     * 空间服务，做 VIEWER/EDITOR 权限校验。
     */
    private final KnowledgeSpaceService spaceService;

    /**
     * 定位知识点并校验其空间 VIEWER 权限，逐条取绑定文档，过滤已删除与跨空间文档后转摘要。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param pointId 知识点标识
     * @return 绑定文档的摘要列表
     */
    @Override
    public List<DocumentSummary> listDocuments(ActorContext actor, Long pointId) {
        KnowledgeBO point = requirePoint(actor, pointId);
        spaceService.requireAccess(
                point.getSpaceId(), KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        return relationRepository
                .selectByKnowledgeId(actor.tenantId(), point.getSpaceId(), pointId)
                .stream()
                .map(
                        relation ->
                                documentRepository.selectById(
                                        actor.tenantId(), relation.getDocId()))
                .filter(Objects::nonNull)
                .filter(document -> Objects.equals(point.getSpaceId(), document.getSpaceId()))
                .map(this::toSummary)
                .toList();
    }

    /**
     * 事务内全量替换知识点绑定的文档：校验 EDITOR 权限与每篇文档同空间后，删旧绑定并批量插入新绑定；
     * 空集合仅解绑。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param pointId 知识点标识
     * @param documentIds 替换后的文档标识集合，空值与重复会被去除，为空表示解绑全部
     * @param relationType 绑定关系类型编码，为空取 RELATED，未知编码抛业务异常
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void replaceDocuments(
            ActorContext actor, Long pointId, List<Long> documentIds, String relationType) {
        KnowledgeBO point = requirePoint(actor, pointId);
        spaceService.requireAccess(
                point.getSpaceId(), KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        List<Long> normalized =
                documentIds == null
                        ? List.of()
                        : documentIds.stream().filter(Objects::nonNull).distinct().toList();
        for (Long documentId : normalized) {
            KnowledgeDocumentBO document = requireDocument(actor, documentId);
            if (!Objects.equals(point.getSpaceId(), document.getSpaceId())) {
                throw new ServiceException("知识点和文档不属于同一知识空间");
            }
        }
        relationRepository.deleteByKnowledgeId(actor.tenantId(), point.getSpaceId(), pointId);
        if (normalized.isEmpty()) {
            return;
        }
        relationRepository.insertBatch(
                actor.tenantId(),
                normalized.stream()
                        .map(
                                documentId -> {
                                    KnowledgeDocRelationBO relation = new KnowledgeDocRelationBO();
                                    relation.setSpaceId(point.getSpaceId());
                                    relation.setDocId(documentId);
                                    relation.setKnowledgeId(pointId);
                                    relation.setRelationType(normalizeRelationType(relationType));
                                    relation.setCreateTime(LocalDateTime.now());
                                    relation.setDelFlag(0);
                                    return relation;
                                })
                        .toList());
    }

    /**
     * 定位文档并校验其空间 VIEWER 权限（未绑空间时跳过），返回其绑定的知识点标识。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @return 绑定的知识点标识列表
     */
    @Override
    public List<Long> listPointIds(ActorContext actor, Long documentId) {
        KnowledgeDocumentBO document = requireDocument(actor, documentId);
        if (document.getSpaceId() != null) {
            spaceService.requireAccess(
                    document.getSpaceId(), KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        }
        return relationRepository
                .selectByDocId(actor.tenantId(), document.getSpaceId(), documentId)
                .stream()
                .map(KnowledgeDocRelationBO::getKnowledgeId)
                .filter(Objects::nonNull)
                .toList();
    }

    /**
     * 事务内全量替换文档绑定的知识点：校验 EDITOR 权限与每个知识点同空间后，删旧绑定并批量插入新绑定
     * ；空集合仅解绑。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param pointIds 替换后的知识点标识集合，空值与重复会被去除，为空表示解绑全部
     * @param relationType 绑定关系类型编码，为空取 RELATED，未知编码抛业务异常
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void replacePoints(
            ActorContext actor, Long documentId, List<Long> pointIds, String relationType) {
        KnowledgeDocumentBO document = requireDocument(actor, documentId);
        Long spaceId = document.getSpaceId();
        if (spaceId != null) {
            spaceService.requireAccess(spaceId, KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        }
        List<Long> normalized =
                pointIds == null
                        ? List.of()
                        : pointIds.stream().filter(Objects::nonNull).distinct().toList();
        for (Long pointId : normalized) {
            KnowledgeBO point = requirePoint(actor, pointId);
            if (!Objects.equals(spaceId, point.getSpaceId())) {
                throw new ServiceException("知识点和文档不属于同一知识空间");
            }
        }
        relationRepository.deleteByDocId(actor.tenantId(), spaceId, documentId);
        if (normalized.isEmpty()) {
            return;
        }
        relationRepository.insertBatch(
                actor.tenantId(),
                normalized.stream()
                        .map(
                                pointId -> {
                                    KnowledgeDocRelationBO relation = new KnowledgeDocRelationBO();
                                    relation.setSpaceId(spaceId);
                                    relation.setDocId(documentId);
                                    relation.setKnowledgeId(pointId);
                                    relation.setRelationType(normalizeRelationType(relationType));
                                    relation.setCreateTime(LocalDateTime.now());
                                    relation.setDelFlag(0);
                                    return relation;
                                })
                        .toList());
    }

    /**
     * 校验 EDITOR 权限后删除文档的知识点绑定，并删除其作为源/目标的全部文档间关系；供文档删除流程在
     * 同一事务内调用。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     */
    @Override
    public void removeDocumentRelations(ActorContext actor, Long documentId) {
        KnowledgeDocumentBO document = requireDocument(actor, documentId);
        if (document.getSpaceId() != null) {
            spaceService.requireAccess(
                    document.getSpaceId(), KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        }
        relationRepository.deleteByDocId(actor.tenantId(), document.getSpaceId(), documentId);
        if (document.getTenantId() != null) {
            documentRelationRepository.deleteByDocument(actor.tenantId(), documentId);
        }
    }

    /**
     * 校验 VIEWER 权限后列出以该文档为源的文档间关系，逐条补目标标题；文档未绑空间时返回空列表。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @return 关系视图列表，目标已删除时标题为空
     */
    @Override
    public List<DocumentRelationView> listDocumentRelations(ActorContext actor, Long documentId) {
        KnowledgeDocumentBO source = requireDocument(actor, documentId);
        if (source.getSpaceId() == null) {
            return List.of();
        }
        spaceService.requireAccess(
                source.getSpaceId(), KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        return documentRelationRepository
                .selectBySource(actor.tenantId(), source.getSpaceId(), documentId)
                .stream()
                .map(relation -> toDocumentRelationView(actor, relation))
                .toList();
    }

    /**
     * 事务内全量替换文档间关系：源文档须已绑空间，校验 EDITOR 权限、禁止自关联、目标同租户同空间后整
     * 体替换；空列表表示清空。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param relations 替换后的关系列表，空项与无目标标识项会被过滤；关系类型为空取 RELATED_TO，未知
     * 编码抛业务异常
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void replaceDocumentRelations(
            ActorContext actor, Long documentId, List<DocumentRelationRequest> relations) {
        KnowledgeDocumentBO source = requireDocument(actor, documentId);
        if (source.getSpaceId() == null || source.getTenantId() == null) {
            throw new ServiceException("文档未绑定知识空间");
        }
        spaceService.requireAccess(
                source.getSpaceId(), KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        List<DocumentRelationRequest> normalized =
                relations == null
                        ? List.of()
                        : relations.stream()
                                .filter(Objects::nonNull)
                                .filter(r -> r.documentId() != null)
                                .toList();
        List<KnowledgeDocumentRelationBO> records =
                normalized.stream()
                        .map(
                                request -> {
                                    if (Objects.equals(documentId, request.documentId())) {
                                        throw new ServiceException("文档不能关联自身");
                                    }
                                    KnowledgeDocumentBO target =
                                            requireDocument(actor, request.documentId());
                                    if (!Objects.equals(source.getSpaceId(), target.getSpaceId())
                                            || !Objects.equals(
                                                    source.getTenantId(), target.getTenantId())) {
                                        throw new ServiceException("文档必须属于同一租户和知识空间");
                                    }
                                    KnowledgeDocumentRelationBO relation =
                                            new KnowledgeDocumentRelationBO();
                                    relation.setTenantId(source.getTenantId());
                                    relation.setSpaceId(source.getSpaceId());
                                    relation.setSourceDocumentId(documentId);
                                    relation.setTargetDocumentId(target.getId());
                                    relation.setRelationType(
                                            normalizeDocumentRelationType(request.relationType()));
                                    relation.setStatus(1);
                                    relation.setDelFlag(0);
                                    return relation;
                                })
                        .toList();
        documentRelationRepository.replace(
                actor.tenantId(), source.getSpaceId(), documentId, records);
    }

    private DocumentRelationView toDocumentRelationView(
            ActorContext actor, KnowledgeDocumentRelationBO relation) {
        KnowledgeDocumentBO target =
                documentRepository.selectById(actor.tenantId(), relation.getTargetDocumentId());
        return new DocumentRelationView(
                relation.getId(),
                relation.getSourceDocumentId(),
                relation.getTargetDocumentId(),
                relation.getRelationType() == null ? null : relation.getRelationType().code(),
                target == null ? null : target.getTitle());
    }

    private DocumentRelationType normalizeDocumentRelationType(String value) {
        if (value == null || value.isBlank()) {
            return DocumentRelationType.RELATED_TO;
        }
        DocumentRelationType type = DocumentRelationType.fromCode(value);
        if (type == null) {
            throw new ServiceException("不支持的文档关系类型: " + value);
        }
        return type;
    }

    private KnowledgeDocRelationType normalizeRelationType(String relationType) {
        if (relationType == null || relationType.isBlank()) {
            return KnowledgeDocRelationType.RELATED;
        }
        KnowledgeDocRelationType type = KnowledgeDocRelationType.fromCode(relationType);
        if (type == null) {
            throw new ServiceException("不支持的文档关联类型: " + relationType);
        }
        return type;
    }

    private KnowledgeBO requirePoint(ActorContext actor, Long pointId) {
        requireActor(actor);
        KnowledgeBO point = knowledgeRepository.findById(actor.tenantId(), pointId);
        if (point == null || point.getSpaceId() == null) {
            throw new ServiceException("知识点不存在: " + pointId);
        }
        return point;
    }

    private KnowledgeDocumentBO requireDocument(ActorContext actor, Long documentId) {
        requireActor(actor);
        KnowledgeDocumentBO document = documentRepository.selectById(actor.tenantId(), documentId);
        if (document == null) {
            throw new ServiceException("文档不存在: " + documentId);
        }
        return document;
    }

    private void requireActor(ActorContext actor) {
        if (actor == null) throw new ServiceException("actor context is required");
    }

    private DocumentSummary toSummary(KnowledgeDocumentBO document) {
        return new DocumentSummary(
                document.getId(),
                document.getSpaceId(),
                document.getTitle(),
                document.getDocType(),
                document.getLifecycleStatus() == null
                        ? null
                        : document.getLifecycleStatus().code(),
                document.getParseStatus() == null ? null : document.getParseStatus().code());
    }
}
