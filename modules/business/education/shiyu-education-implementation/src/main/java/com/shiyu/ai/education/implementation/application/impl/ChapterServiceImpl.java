package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.ChapterService;
import com.shiyu.ai.education.implementation.domain.model.ChapterBO;
import com.shiyu.ai.education.implementation.domain.model.KnowledgeTextbookBO;
import com.shiyu.ai.education.implementation.domain.port.repository.ChapterRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.KnowledgeTextbookRepository;
import com.shiyu.ai.education.implementation.web.dto.ChapterResponse;
import com.shiyu.ai.education.implementation.web.request.ChapterRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 教材章节树的维护，以及章节与知识点关联的全量替换。
 * <p>所有方法要求 actor 非空并以其租户标识限定范围；删除章节前必须先删子章节，删除时一并清理知识点关联。
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("lambda")
public class ChapterServiceImpl implements ChapterService {

    /**
     * 章节仓储，按租户与主键、教材、父章节读写章节。
     */
    private final ChapterRepository chapterRepository;
    /**
     * 章节知识点关联仓储，维护章节到知识点的挂载关系。
     */
    private final KnowledgeTextbookRepository knowledgeTextbookRepository;

    /**
     * 按主键取单个章节。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param id 章节主键
     * @return 章节响应；不存在时为 null
     */
    @Override
    public ChapterResponse getById(ActorContext actor, Long id) {
        ChapterBO bo = chapterRepository.selectById(requireActor(actor).tenantId(), id);
        return MapstructUtils.convert(bo, ChapterResponse.class);
    }

    /**
     * 列出某教材下的全部章节，不组装树形结构，顺序由仓储决定。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param textbookId 教材主键
     * @return 该教材的章节响应列表
     */
    @Override
    public List<ChapterResponse> listByTextbookId(ActorContext actor, Long textbookId) {
        List<ChapterBO> boList =
                chapterRepository.selectByTextbookId(requireActor(actor).tenantId(), textbookId);
        return MapstructUtils.convert(boList, ChapterResponse.class);
    }

    /**
     * 列出某教材的根章节，根的判定由仓储完成。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param textbookId 教材主键
     * @return 根章节响应列表
     */
    @Override
    public List<ChapterResponse> listRootChapters(ActorContext actor, Long textbookId) {
        List<ChapterBO> boList =
                chapterRepository.selectRootChapters(requireActor(actor).tenantId(), textbookId);
        return MapstructUtils.convert(boList, ChapterResponse.class);
    }

    /**
     * 列出某章节的直接子章节。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param parentId 父章节主键
     * @return 直接子章节响应列表
     */
    @Override
    public List<ChapterResponse> listByParentId(ActorContext actor, Long parentId) {
        List<ChapterBO> boList =
                chapterRepository.selectByParentId(requireActor(actor).tenantId(), parentId);
        return MapstructUtils.convert(boList, ChapterResponse.class);
    }

    /**
     * 取某教材的完整章节树：一次取全部章节后按 parentId 在内存中递归组装。
     * <p>同级按 chapterOrder 升序（为空排最后）、再按主键升序；parentId 为空、为 0 或指向集合外节点的章节作为根节点，不丢弃孤儿节点。
     * 组装时记录已访问节点，parentId 构成环时不再重复展开；环上无法从根到达的节点补作根节点返回。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param textbookId 教材主键
     * @return 根章节响应列表，每个节点的 children 含其全部子孙章节，叶子节点 children 为空列表
     */
    @Override
    public List<ChapterResponse> getChapterTree(ActorContext actor, Long textbookId) {
        List<ChapterBO> chapters =
                chapterRepository.selectByTextbookId(requireActor(actor).tenantId(), textbookId);
        Map<Long, ChapterBO> byId = new HashMap<>();
        Map<Long, List<ChapterBO>> childrenByParent = new HashMap<>();
        for (ChapterBO chapter : chapters) {
            if (chapter.getId() != null) {
                byId.put(chapter.getId(), chapter);
            }
        }
        List<ChapterBO> roots = new ArrayList<>();
        for (ChapterBO chapter : chapters) {
            Long parentId = chapter.getParentId();
            if (parentId == null || parentId == 0L || !byId.containsKey(parentId)) {
                roots.add(chapter);
            } else {
                childrenByParent.computeIfAbsent(parentId, key -> new ArrayList<>()).add(chapter);
            }
        }
        Comparator<ChapterBO> order =
                Comparator.comparing(
                                ChapterBO::getChapterOrder,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(
                                ChapterBO::getId, Comparator.nullsLast(Comparator.naturalOrder()));
        roots.sort(order);
        childrenByParent.values().forEach(children -> children.sort(order));
        Set<Long> visited = new HashSet<>();
        List<ChapterResponse> tree = new ArrayList<>();
        for (ChapterBO root : roots) {
            tree.add(toTreeNode(root, childrenByParent, visited));
        }
        // parentId 成环的节点无法从根到达：补作根节点，环内已访问节点不再重复展开。
        for (ChapterBO chapter : chapters) {
            if (chapter.getId() == null || !visited.contains(chapter.getId())) {
                tree.add(toTreeNode(chapter, childrenByParent, visited));
            }
        }
        return tree;
    }

    private static ChapterResponse toTreeNode(
            ChapterBO chapter, Map<Long, List<ChapterBO>> childrenByParent, Set<Long> visited) {
        List<ChapterResponse> children = new ArrayList<>();
        if (chapter.getId() == null || visited.add(chapter.getId())) {
            for (ChapterBO child :
                    childrenByParent.getOrDefault(chapter.getId(), List.of())) {
                if (child.getId() == null || !visited.contains(child.getId())) {
                    children.add(toTreeNode(child, childrenByParent, visited));
                }
            }
        }
        return new ChapterResponse(
                chapter.getId(),
                chapter.getTextbookId(),
                chapter.getParentId(),
                chapter.getName(),
                chapter.getChapterOrder(),
                children);
    }

    /**
     * 新建章节并落库，事务内完成。
     * <p>父章节为空时按 0（根）写入，排序号为空时按 0 写入，状态为空时按 1 写入；不校验教材与父章节是否存在。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识作为章节归属租户
     * @param request 教材主键、章节名、父章节主键、排序号与状态
     * @return 落库后的章节响应
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ChapterResponse create(ActorContext actor, ChapterRequest request) {
        actor = requireActor(actor);
        ChapterBO chapter = new ChapterBO();
        applyRequest(chapter, request);
        chapterRepository.insert(actor.tenantId(), chapter);
        return MapstructUtils.convert(chapter, ChapterResponse.class);
    }

    /**
     * 覆盖更新章节的教材、名称、父章节、排序号与状态，事务内完成。
     * <p>章节不存在时抛 {@code ServiceException}；父章节、排序号、状态为空时分别重置为 0、0、1，而非保留原值。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定读写范围
     * @param id 待更新章节主键
     * @param request 更新后的教材主键、章节名、父章节主键、排序号与状态
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ActorContext actor, Long id, ChapterRequest request) {
        actor = requireActor(actor);
        ChapterBO chapter = chapterRepository.selectById(actor.tenantId(), id);
        if (chapter == null) {
            throw new ServiceException("章节不存在: " + id);
        }
        applyRequest(chapter, request);
        chapterRepository.update(actor.tenantId(), chapter);
    }

    /**
     * 删除章节并清理其知识点关联，事务内完成。
     * <p>章节不存在时抛 {@code ServiceException}（章节不存在）；仍有子章节时抛 {@code ServiceException}（请先删除子章节）；先删关联再删章节本身。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定删除范围
     * @param id 待删除章节主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(ActorContext actor, Long id) {
        actor = requireActor(actor);
        if (chapterRepository.selectById(actor.tenantId(), id) == null) {
            throw new ServiceException("章节不存在: " + id);
        }
        if (!chapterRepository.selectByParentId(actor.tenantId(), id).isEmpty()) {
            throw new ServiceException("请先删除子章节");
        }
        knowledgeTextbookRepository.deleteByChapterId(actor.tenantId(), id);
        chapterRepository.deleteById(actor.tenantId(), id);
    }

    /**
     * 列出章节挂载的知识点主键，去掉空值并去重，保持关联查询中的首次出现顺序。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param chapterId 章节主键
     * @return 去重后的知识点主键列表
     */
    @Override
    public List<Long> listKnowledgeIds(ActorContext actor, Long chapterId) {
        return knowledgeTextbookRepository
                .selectByChapterId(requireActor(actor).tenantId(), chapterId)
                .stream()
                .map(KnowledgeTextbookBO::getKnowledgeId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    /**
     * 全量替换章节挂载的知识点，事务内完成。
     * <p>章节不存在时抛 {@code ServiceException}；先删除全部旧关联，入参为空（null）时只清空不重建。重建时去掉空值并去重、保持入参顺序，
     * 新关联的教材主键取自章节本身，状态固定为 1。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定读写范围
     * @param chapterId 章节主键
     * @param knowledgeIds 替换后的知识点主键集合，可为 null 表示清空
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void replaceKnowledgeIds(ActorContext actor, Long chapterId, List<Long> knowledgeIds) {
        actor = requireActor(actor);
        ChapterBO chapter = chapterRepository.selectById(actor.tenantId(), chapterId);
        if (chapter == null) {
            throw new ServiceException("章节不存在: " + chapterId);
        }
        knowledgeTextbookRepository.deleteByChapterId(actor.tenantId(), chapterId);
        if (knowledgeIds == null) {
            return;
        }
        java.util.Set<Long> distinctKnowledgeIds = new java.util.LinkedHashSet<>();
        for (Long knowledgeId : knowledgeIds) {
            if (knowledgeId != null) {
                distinctKnowledgeIds.add(knowledgeId);
            }
        }
        for (Long knowledgeId : distinctKnowledgeIds) {
            KnowledgeTextbookBO relation = new KnowledgeTextbookBO();
            relation.setChapterId(chapterId);
            relation.setTextbookId(chapter.getTextbookId());
            relation.setKnowledgeId(knowledgeId);
            relation.setStatus(1);
            knowledgeTextbookRepository.insert(actor.tenantId(), relation);
        }
    }

    private static void applyRequest(ChapterBO chapter, ChapterRequest request) {
        chapter.setTextbookId(request.getTextbookId());
        chapter.setName(request.getName());
        chapter.setParentId(request.getParentId() == null ? 0L : request.getParentId());
        chapter.setChapterOrder(request.getChapterOrder() == null ? 0 : request.getChapterOrder());
        chapter.setStatus(request.getStatus() == null ? 1 : request.getStatus());
    }

    private static ActorContext requireActor(ActorContext actor) {
        return Objects.requireNonNull(actor, "actor is required");
    }
}
