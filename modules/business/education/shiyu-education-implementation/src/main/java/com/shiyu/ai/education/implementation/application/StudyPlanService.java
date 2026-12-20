package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.education.implementation.web.dto.StudyPlanResponse;
import com.shiyu.ai.education.implementation.web.request.StudyPlanRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 学习计划服务：维护学生的计划（名称、起止日期、状态）及其按日排布的计划项。
 * 新建计划一律为进行中（状态 0）；状态编码另有 1 已完成、2 已放弃。
 */
public interface StudyPlanService {

    /**
     * 按标识读取单个学习计划。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 学习计划标识
     * @return 计划详情；不存在或不在本租户时为 null
     */
    StudyPlanResponse getById(ActorContext actor, Long id);

    /**
     * 列出某学生的全部学习计划，不限状态。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @return 该学生的计划列表，无计划时为空列表
     */
    List<StudyPlanResponse> listByStudentId(ActorContext actor, Long studentId);

    /**
     * 列出某学生进行中的学习计划（状态为 0），已完成与已放弃的不含在内。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @return 进行中的计划列表，无进行中计划时为空列表
     */
    List<StudyPlanResponse> listActiveByStudent(ActorContext actor, Long studentId);

    /**
     * 新建学习计划并落库，状态强制为进行中（0），请求中的状态不生效；
     * 起止日期未填时留空。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param plan 计划字段，含 studentId、name、startDate、endDate
     * @return 落库后的学习计划，含生成的标识
     */
    StudyPlanResponse create(ActorContext actor, StudyPlanRequest plan);

    /**
     * 部分更新学习计划：仅覆盖请求中非空的名称、起止日期与状态。
     * 计划不存在时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param plan 计划字段，id 指定待更新计划
     */
    void update(ActorContext actor, StudyPlanRequest plan);

    /**
     * 按标识删除学习计划并级联删除其计划项；计划不存在时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 待删除的学习计划标识
     */
    void deleteById(ActorContext actor, Long id);

    /**
     * 汇总某学生今日的学习任务：先取其全部计划，再取这些计划中计划日期为今天的计划项，按顺序号升序。
     * 不限计划状态；学生无任何计划或今日无计划项时返回空列表。
     * 任务中的知识点名称未填充（为 null）。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @return 今日任务列表
     */
    List<com.shiyu.ai.education.implementation.web.dto.DailyTaskResponse> getTodayTasks(
            ActorContext actor, Long studentId);
}
