package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.SubjectService;
import com.shiyu.ai.education.implementation.domain.model.SubjectBO;
import com.shiyu.ai.education.implementation.domain.port.repository.SubjectRepository;
import com.shiyu.ai.education.implementation.web.dto.SubjectResponse;
import com.shiyu.ai.education.implementation.web.request.SubjectRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 学科字典的查询、分页、新增、更新与删除，学科以编码供课程、教材、题目等引用。
 * <p>所有方法要求 actor 非空并以其租户标识限定范围；本层不校验学科编码是否重复，更新或删除不存在的学科时抛异常，编码仍被引用时拒绝删除。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubjectServiceImpl implements SubjectService {

    /**
     * 学科仓储，按租户与主键、编码、学段读写学科并分页。
     */
    private final SubjectRepository subjectRepository;

    /**
     * 按主键取单个学科。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param id 学科主键
     * @return 学科响应；不存在时为 null
     */
    @Override
    public SubjectResponse getById(ActorContext actor, Long id) {
        SubjectBO bo = subjectRepository.selectById(requireActor(actor).tenantId(), id);
        return MapstructUtils.convert(bo, SubjectResponse.class);
    }

    /**
     * 按学科编码取单个学科。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param code 学科编码，精确匹配
     * @return 学科响应；不存在时为 null
     */
    @Override
    public SubjectResponse getByCode(ActorContext actor, String code) {
        SubjectBO bo = subjectRepository.selectByCode(requireActor(actor).tenantId(), code);
        return MapstructUtils.convert(bo, SubjectResponse.class);
    }

    /**
     * 列出某学段的全部学科。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param gradeLevel 学段字符串，精确匹配
     * @return 该学段的学科响应列表
     */
    @Override
    public List<SubjectResponse> listByGradeLevel(ActorContext actor, String gradeLevel) {
        List<SubjectBO> boList =
                subjectRepository.selectByGradeLevel(requireActor(actor).tenantId(), gradeLevel);
        return MapstructUtils.convert(boList, SubjectResponse.class);
    }

    /**
     * 分页列出本租户学科。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param pageNum 页码，原样传给仓储
     * @param pageSize 每页条数，原样传给仓储
     * @return 本页学科响应与总条数
     */
    @Override
    public PageData<SubjectResponse> page(ActorContext actor, int pageNum, int pageSize) {
        PageData<SubjectBO> boPage =
                subjectRepository.selectPage(requireActor(actor).tenantId(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize));
        List<SubjectResponse> items =
                MapstructUtils.convert(boPage.getItems(), SubjectResponse.class);
        return new PageData<>(items, boPage.getTotal());
    }

    /**
     * 新建学科并落库，事务内完成；状态为空时按 1 写入，不校验编码重复。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识作为学科归属租户
     * @param request 学科编码、名称、学段、图标、排序号与状态
     * @return 落库后的学科响应
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SubjectResponse create(ActorContext actor, SubjectRequest request) {
        actor = requireActor(actor);
        SubjectBO bo = new SubjectBO();
        bo.setCode(request.getCode());
        bo.setName(request.getName());
        bo.setGradeLevel(request.getGradeLevel());
        bo.setIcon(request.getIcon());
        bo.setSortOrder(request.getSortOrder());
        bo.setStatus(request.getStatus() == null ? 1 : request.getStatus());
        subjectRepository.insert(actor.tenantId(), bo);
        return MapstructUtils.convert(bo, SubjectResponse.class);
    }

    /**
     * 覆盖更新学科字典项，事务内完成。
     * <p>以入参主键定位，学科不存在时抛 {@code ServiceException}（学科不存在）；状态为空时保留原值，其余字段为空会覆盖清空原值；改编码不处理已引用旧编码的数据。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定读写范围
     * @param request 学科主键及更新后的编码、名称、学段、图标、排序号与状态
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ActorContext actor, SubjectRequest request) {
        actor = requireActor(actor);
        SubjectBO bo = subjectRepository.selectById(actor.tenantId(), request.getId());
        if (bo == null) {
            throw new ServiceException("学科不存在: " + request.getId());
        }
        bo.setCode(request.getCode());
        bo.setName(request.getName());
        bo.setGradeLevel(request.getGradeLevel());
        bo.setIcon(request.getIcon());
        bo.setSortOrder(request.getSortOrder());
        if (request.getStatus() != null) bo.setStatus(request.getStatus());
        subjectRepository.update(actor.tenantId(), bo);
    }

    /**
     * 按主键删除学科，事务内完成。
     * <p>学科不存在时抛 {@code ServiceException}（学科不存在）；其编码仍被课程、教材、题目、资源或考试以 subjectCode 引用时拒绝删除，
     * 避免引用方学科归类悬空。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定删除范围
     * @param id 待删除学科主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(ActorContext actor, Long id) {
        actor = requireActor(actor);
        SubjectBO bo = subjectRepository.selectById(actor.tenantId(), id);
        if (bo == null) {
            throw new ServiceException("学科不存在: " + id);
        }
        if (subjectRepository.existsReferencesByCode(actor.tenantId(), bo.getCode())) {
            throw new ServiceException("学科编码已被引用，不能删除");
        }
        subjectRepository.deleteById(actor.tenantId(), id);
    }

    private static ActorContext requireActor(ActorContext actor) {
        return java.util.Objects.requireNonNull(actor, "actor is required");
    }
}
