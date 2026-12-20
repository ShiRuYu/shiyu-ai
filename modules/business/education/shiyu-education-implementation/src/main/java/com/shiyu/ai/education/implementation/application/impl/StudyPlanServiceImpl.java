package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.StudyPlanService;
import com.shiyu.ai.education.implementation.domain.enums.StudyPlanStatus;
import com.shiyu.ai.education.implementation.domain.model.StudyPlanBO;
import com.shiyu.ai.education.implementation.domain.model.StudyPlanItemBO;
import com.shiyu.ai.education.implementation.domain.port.repository.StudyPlanItemRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.StudyPlanRepository;
import com.shiyu.ai.education.implementation.web.dto.DailyTaskResponse;
import com.shiyu.ai.education.implementation.web.dto.StudyPlanResponse;
import com.shiyu.ai.education.implementation.web.request.StudyPlanRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 学习计划主表的查询、新增、部分更新与删除，以及今日计划项的聚合。
 * <p>新建计划状态固定为进行中（0）；更新只改非空字段且不能改所属学生，更新或删除不存在的计划时抛异常；删除计划时级联清理计划项。今日任务跨该学生全部计划取项，不限于进行中的计划。所有读写以 actor
 * 的租户标识限定范围。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StudyPlanServiceImpl implements StudyPlanService {

    /**
     * 学习计划仓储，按租户与主键、学生读写计划，并筛进行中的计划。
     */
    private final StudyPlanRepository studyPlanRepository;
    /**
     * 学习计划项仓储，按租户与计划主键集合查询今日计划项。
     */
    private final StudyPlanItemRepository studyPlanItemRepository;

    /**
     * 按主键取单个学习计划，不含计划项明细。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param id 学习计划主键
     * @return 学习计划响应；不存在时为 null
     */
    @Override
    public StudyPlanResponse getById(ActorContext actor, Long id) {
        StudyPlanBO bo = studyPlanRepository.selectById(actor.tenantId(), id);
        return MapstructUtils.convert(bo, StudyPlanResponse.class);
    }

    /**
     * 列出某学生的全部学习计划，不限状态。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @return 该学生的学习计划响应列表
     */
    @Override
    public List<StudyPlanResponse> listByStudentId(ActorContext actor, Long studentId) {
        List<StudyPlanBO> boList =
                studyPlanRepository.selectByStudentId(actor.tenantId(), studentId);
        return MapstructUtils.convert(boList, StudyPlanResponse.class);
    }

    /**
     * 列出某学生进行中的学习计划，进行中状态由仓储筛选。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @return 进行中的学习计划响应列表
     */
    @Override
    public List<StudyPlanResponse> listActiveByStudent(ActorContext actor, Long studentId) {
        List<StudyPlanBO> boList =
                studyPlanRepository.selectActiveByStudent(actor.tenantId(), studentId);
        return MapstructUtils.convert(boList, StudyPlanResponse.class);
    }

    /**
     * 新建学习计划并落库，事务内完成。
     * <p>状态固定写入进行中（0），不取入参状态；开始与结束日期为空时不写入；不生成计划项明细。
     *
     * @param actor 操作主体上下文，取其租户标识作为计划归属租户
     * @param request 学生主键、计划名、开始日期与结束日期
     * @return 落库后的学习计划响应
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public StudyPlanResponse create(ActorContext actor, StudyPlanRequest request) {
        StudyPlanBO bo = new StudyPlanBO();
        bo.setStudentId(request.getStudentId());
        bo.setName(request.getName());
        if (request.getStartDate() != null) bo.setStartDate(request.getStartDate());
        if (request.getEndDate() != null) bo.setEndDate(request.getEndDate());
        bo.setStatus(StudyPlanStatus.ACTIVE.getCode());
        studyPlanRepository.insert(actor.tenantId(), bo);
        return MapstructUtils.convert(bo, StudyPlanResponse.class);
    }

    /**
     * 部分更新学习计划，事务内完成，只改入参非空的字段，所属学生不可改。
     * <p>以入参主键定位，计划不存在时抛 {@code ServiceException}（学习计划不存在）；状态以字符串编码传入并转成整数，非数字字符串会抛错。
     *
     * @param actor 操作主体上下文，取其租户标识限定读写范围
     * @param request 学习计划主键及待改的名称、开始日期、结束日期与状态编码字符串，空字段不改
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ActorContext actor, StudyPlanRequest request) {
        StudyPlanBO bo = studyPlanRepository.selectById(actor.tenantId(), request.getId());
        if (bo == null) {
            throw new ServiceException("学习计划不存在: " + request.getId());
        }
        if (request.getName() != null) bo.setName(request.getName());
        if (request.getStartDate() != null) bo.setStartDate(request.getStartDate());
        if (request.getEndDate() != null) bo.setEndDate(request.getEndDate());
        if (request.getStatus() != null) bo.setStatus(Integer.valueOf(request.getStatus()));
        studyPlanRepository.update(actor.tenantId(), bo);
    }

    /**
     * 按主键删除学习计划并级联清理其计划项明细，事务内完成；计划不存在时抛 {@code ServiceException}（学习计划不存在）。
     *
     * @param actor 操作主体上下文，取其租户标识限定删除范围
     * @param id 待删除学习计划主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(ActorContext actor, Long id) {
        if (studyPlanRepository.selectById(actor.tenantId(), id) == null) {
            throw new ServiceException("学习计划不存在: " + id);
        }
        studyPlanItemRepository.deleteByPlanId(actor.tenantId(), id);
        studyPlanRepository.deleteById(actor.tenantId(), id);
    }

    /**
     * 聚合某学生今日的计划项，跨其全部学习计划取项，不限于进行中的计划。
     * <p>学生没有任何计划时返回空列表；知识点名称未回填恒为 null，计划日期以字符串形式给出，状态、状态说明与排序号原样透传。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @return 今日计划项列表；无计划时为空列表
     */
    @Override
    public List<DailyTaskResponse> getTodayTasks(ActorContext actor, Long studentId) {
        List<StudyPlanBO> plans =
                studyPlanRepository.selectByStudentId(actor.tenantId(), studentId);
        List<Long> planIds = plans.stream().map(StudyPlanBO::getId).collect(Collectors.toList());
        if (planIds.isEmpty()) return List.of();
        List<StudyPlanItemBO> items =
                studyPlanItemRepository.selectTodayItems(actor.tenantId(), planIds);
        return items.stream()
                .map(
                        item ->
                                new DailyTaskResponse(
                                        item.getId(),
                                        item.getKnowledgeId(),
                                        null,
                                        item.getPlanDate().toString(),
                                        item.getStatus(),
                                        item.getStatusDesc(),
                                        item.getOrderNo()))
                .collect(Collectors.toList());
    }
}
