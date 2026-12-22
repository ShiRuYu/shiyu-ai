package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.ResourceService;
import com.shiyu.ai.education.implementation.domain.model.ResourceBO;
import com.shiyu.ai.education.implementation.domain.port.repository.ResourceRepository;
import com.shiyu.ai.education.implementation.web.dto.ResourceResponse;
import com.shiyu.ai.education.implementation.web.request.ResourceRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 学习资源档案的查询、分页、全量列出、新增、更新与删除。
 * <p>全量列出供资源推荐做候选匹配；更新或删除不存在的资源时抛异常，删除时级联清理知识点关联。所有读写以 actor 的租户标识限定范围。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResourceServiceImpl implements ResourceService {

    /**
     * 学习资源仓储，按租户与主键、学科编码、类型读写资源并分页、全量查询。
     */
    private final ResourceRepository resourceRepository;

    /**
     * 按主键取单个学习资源。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param id 资源主键
     * @return 资源响应；不存在时为 null
     */
    @Override
    public ResourceResponse getById(ActorContext actor, Long id) {
        ResourceBO bo = resourceRepository.selectById(actor.tenantId(), id);
        return MapstructUtils.convert(bo, ResourceResponse.class);
    }

    /**
     * 列出某学科编码下的全部学习资源。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param subjectCode 学科编码，精确匹配
     * @return 该学科的资源响应列表
     */
    @Override
    public List<ResourceResponse> listBySubjectCode(ActorContext actor, String subjectCode) {
        List<ResourceBO> boList =
                resourceRepository.selectBySubjectCode(actor.tenantId(), subjectCode);
        return MapstructUtils.convert(boList, ResourceResponse.class);
    }

    /**
     * 列出某类型的全部学习资源，类型按字符串原样匹配，不做枚举校验。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param type 资源类型字符串
     * @return 该类型的资源响应列表
     */
    @Override
    public List<ResourceResponse> listByType(ActorContext actor, String type) {
        List<ResourceBO> boList = resourceRepository.selectByType(actor.tenantId(), type);
        return MapstructUtils.convert(boList, ResourceResponse.class);
    }

    /**
     * 分页列出本租户学习资源。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param pageNum 页码，原样传给仓储
     * @param pageSize 每页条数，原样传给仓储
     * @return 本页资源响应与总条数
     */
    @Override
    public PageData<ResourceResponse> page(ActorContext actor, int pageNum, int pageSize) {
        PageData<ResourceBO> boPage =
                resourceRepository.selectPage(actor.tenantId(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize));
        List<ResourceResponse> items =
                MapstructUtils.convert(boPage.getItems(), ResourceResponse.class);
        return new PageData<>(items, boPage.getTotal());
    }

    /**
     * 新建学习资源并落库，事务内完成；状态为空时按 1 写入。
     *
     * @param actor 操作主体上下文，取其租户标识作为资源归属租户
     * @param request 资源名、类型、学科编码、年级、难度、封面地址、资源地址、简介与状态
     * @return 落库后的资源响应
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ResourceResponse create(ActorContext actor, ResourceRequest request) {
        ResourceBO bo = new ResourceBO();
        bo.setName(request.getName());
        bo.setType(request.getType());
        bo.setSubjectCode(request.getSubjectCode());
        bo.setGrade(request.getGrade());
        bo.setDifficulty(request.getDifficulty());
        bo.setCoverUrl(request.getCoverUrl());
        bo.setUrl(request.getUrl());
        bo.setDescription(request.getDescription());
        bo.setStatus(request.getStatus() == null ? 1 : request.getStatus());
        resourceRepository.insert(actor.tenantId(), bo);
        return MapstructUtils.convert(bo, ResourceResponse.class);
    }

    /**
     * 覆盖更新学习资源档案，事务内完成。
     * <p>以入参主键定位，资源不存在时抛 {@code ServiceException}（资源不存在）；状态为空时保留原值，其余字段为空会覆盖清空原值。
     *
     * @param actor 操作主体上下文，取其租户标识限定读写范围
     * @param request 资源主键及更新后的名称、类型、学科编码、年级、难度、封面地址、资源地址、简介与状态
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ActorContext actor, ResourceRequest request) {
        ResourceBO bo = resourceRepository.selectById(actor.tenantId(), request.getId());
        if (bo == null) {
            throw new ServiceException("资源不存在: " + request.getId());
        }
        bo.setName(request.getName());
        bo.setType(request.getType());
        bo.setSubjectCode(request.getSubjectCode());
        bo.setGrade(request.getGrade());
        bo.setDifficulty(request.getDifficulty());
        bo.setCoverUrl(request.getCoverUrl());
        bo.setUrl(request.getUrl());
        bo.setDescription(request.getDescription());
        if (request.getStatus() != null) bo.setStatus(request.getStatus());
        resourceRepository.update(actor.tenantId(), bo);
    }

    /**
     * 列出本租户全部学习资源，不分页，供资源推荐做候选匹配。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @return 全部资源响应列表
     */
    @Override
    public List<ResourceResponse> listAll(ActorContext actor) {
        List<ResourceBO> boList = resourceRepository.selectAll(actor.tenantId());
        return MapstructUtils.convert(boList, ResourceResponse.class);
    }

    /**
     * 按主键删除学习资源并级联清理它与知识点的关联，事务内完成；资源不存在时抛 {@code ServiceException}（资源不存在）。
     *
     * @param actor 操作主体上下文，取其租户标识限定删除范围
     * @param id 待删除资源主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(ActorContext actor, Long id) {
        if (resourceRepository.selectById(actor.tenantId(), id) == null) {
            throw new ServiceException("资源不存在: " + id);
        }
        resourceRepository.deleteKnowledgeLinksByResourceId(actor.tenantId(), id);
        resourceRepository.deleteById(actor.tenantId(), id);
    }
}
