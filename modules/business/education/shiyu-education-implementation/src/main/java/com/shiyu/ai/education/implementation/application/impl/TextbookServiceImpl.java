package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.TextbookService;
import com.shiyu.ai.education.implementation.domain.model.TextbookBO;
import com.shiyu.ai.education.implementation.domain.port.repository.KnowledgeTextbookRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.TextbookRepository;
import com.shiyu.ai.education.implementation.web.dto.TextbookResponse;
import com.shiyu.ai.education.implementation.web.request.TextbookRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 教材档案的分页、查询、全量列出、新增、更新与删除，教材以学科编码与年级归类，章节树另行维护。
 * <p>所有方法要求 actor 非空并以其租户标识限定范围；更新或删除不存在的教材时抛异常，仍有章节或课程引用时拒绝删除，知识点关联随删除级联清理。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TextbookServiceImpl implements TextbookService {

    /**
     * 分页列出本租户教材。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param pageNum 页码，原样传给仓储
     * @param pageSize 每页条数，原样传给仓储
     * @return 本页教材响应与总条数
     */
    @Override
    public PageData<TextbookResponse> page(ActorContext actor, int pageNum, int pageSize) {
        PageData<TextbookBO> boPage =
                textbookRepository.selectPage(requireActor(actor).tenantId(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize));
        List<TextbookResponse> items =
                MapstructUtils.convert(boPage.getItems(), TextbookResponse.class);
        return new PageData<>(items, boPage.getTotal());
    }

    /**
     * 教材仓储，按租户与主键、学科年级读写教材并分页、全量查询。
     */
    private final TextbookRepository textbookRepository;

    /**
     * 知识点教材关联仓储，删除教材时级联清理关联。
     */
    private final KnowledgeTextbookRepository knowledgeTextbookRepository;

    /**
     * 按主键取单个教材。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param id 教材主键
     * @return 教材响应；不存在时为 null
     */
    @Override
    public TextbookResponse getById(ActorContext actor, Long id) {
        TextbookBO bo = textbookRepository.selectById(requireActor(actor).tenantId(), id);
        return MapstructUtils.convert(bo, TextbookResponse.class);
    }

    /**
     * 列出同时匹配学科编码与年级的教材。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param subjectCode 学科编码，精确匹配
     * @param grade 年级值，精确匹配
     * @return 匹配的教材响应列表
     */
    @Override
    public List<TextbookResponse> listBySubjectAndGrade(
            ActorContext actor, String subjectCode, Integer grade) {
        List<TextbookBO> boList =
                textbookRepository.selectBySubjectAndGrade(
                        requireActor(actor).tenantId(), subjectCode, grade);
        return MapstructUtils.convert(boList, TextbookResponse.class);
    }

    /**
     * 列出本租户全部教材，不分页。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @return 全部教材响应列表
     */
    public List<TextbookResponse> listAll(ActorContext actor) {
        List<TextbookBO> boList = textbookRepository.selectAll(requireActor(actor).tenantId());
        return MapstructUtils.convert(boList, TextbookResponse.class);
    }

    /**
     * 新建教材并落库，事务内完成；状态为空时按 1 写入，不校验 ISBN 重复。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识作为教材归属租户
     * @param request 教材名、学科编码、年级、出版社、ISBN 与状态
     * @return 落库后的教材响应
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public TextbookResponse create(ActorContext actor, TextbookRequest request) {
        actor = requireActor(actor);
        TextbookBO bo = new TextbookBO();
        bo.setName(request.getName());
        bo.setSubjectCode(request.getSubjectCode());
        bo.setGrade(request.getGrade());
        bo.setPublisher(request.getPublisher());
        bo.setIsbn(request.getIsbn());
        bo.setStatus(request.getStatus() == null ? 1 : request.getStatus());
        textbookRepository.insert(actor.tenantId(), bo);
        return MapstructUtils.convert(bo, TextbookResponse.class);
    }

    /**
     * 覆盖更新教材档案，事务内完成。
     * <p>以入参主键定位，教材不存在时抛 {@code ServiceException}（教材不存在）；状态为空时保留原值，其余字段为空会覆盖清空原值。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定读写范围
     * @param request 教材主键及更新后的名称、学科编码、年级、出版社、ISBN 与状态
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ActorContext actor, TextbookRequest request) {
        actor = requireActor(actor);
        TextbookBO bo = textbookRepository.selectById(actor.tenantId(), request.getId());
        if (bo == null) {
            throw new ServiceException("教材不存在: " + request.getId());
        }
        bo.setName(request.getName());
        bo.setSubjectCode(request.getSubjectCode());
        bo.setGrade(request.getGrade());
        bo.setPublisher(request.getPublisher());
        bo.setIsbn(request.getIsbn());
        if (request.getStatus() != null) bo.setStatus(request.getStatus());
        textbookRepository.update(actor.tenantId(), bo);
    }

    /**
     * 按主键删除教材并级联清理其知识点关联，事务内完成。
     * <p>教材不存在时抛 {@code ServiceException}（教材不存在）；仍有章节或课程引用该教材时拒绝删除，须先删除章节并解除课程引用。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定删除范围
     * @param id 待删除教材主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(ActorContext actor, Long id) {
        actor = requireActor(actor);
        if (textbookRepository.selectById(actor.tenantId(), id) == null) {
            throw new ServiceException("教材不存在: " + id);
        }
        if (textbookRepository.existsReferences(actor.tenantId(), id)) {
            throw new ServiceException("教材仍有章节或课程引用，不能删除");
        }
        knowledgeTextbookRepository.deleteByTextbookId(actor.tenantId(), id);
        textbookRepository.deleteById(actor.tenantId(), id);
    }

    private static ActorContext requireActor(ActorContext actor) {
        return java.util.Objects.requireNonNull(actor, "actor is required");
    }
}
