package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.education.implementation.web.dto.StudyRecordResponse;
import com.shiyu.ai.education.implementation.web.request.StudyRecordRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 学习分析服务：落库学习记录，并基于记录与能力值汇总雷达图、概览、薄弱点和近 7 天趋势。
 * 统计口径以学习记录为准：练习题量只数 PRACTICE 记录，薄弱点指综合掌握度低于 60 的知识点。
 */
public interface AnalyticsService {

    /**
     * 列出某学生的全部学习记录（学习/练习/复习/考试均含），不分页。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @return 该学生的学习记录列表，无记录时为空列表
     */
    List<StudyRecordResponse> listRecordsByStudent(ActorContext actor, Long studentId);

    /**
     * 列出某学生在单个知识点上的学习记录，用于回溯该知识点的学习与练习轨迹。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @param knowledgeId 知识点标识
     * @return 该学生该知识点的学习记录列表，无记录时为空列表
     */
    List<StudyRecordResponse> listRecordsByStudentAndKnowledge(
            ActorContext actor, Long studentId, Long knowledgeId);

    /**
     * 新增一条学习记录，保存学生、知识点、题目、得分、正确率与耗时。
     * 记录类型编码（LEARN/PRACTICE/REVIEW/EXAM）无法解析时拒绝落库并抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param request 学习记录字段，含 studentId、knowledgeId、recordType、questionId、score、accuracy、durationSec
     * @return 落库后的学习记录，含生成的标识
     */
    StudyRecordResponse createRecord(ActorContext actor, StudyRecordRequest request);

    /**
     * 取某学生在某知识点上的能力雷达图数据：六维分数加综合掌握度。
     * 无能力记录或某维为空时该维按 0 返回，不抛错。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @param knowledgeId 知识点标识
     * @return 六维分数映射（remember/understand/apply/analyze/evaluate/create）与综合掌握度
     */
    com.shiyu.ai.education.implementation.web.dto.AbilityRadarResponse getAbilityRadar(
            ActorContext actor, Long studentId, Long knowledgeId);

    /**
     * 汇总某学生的学习概览：学习天数、涉及知识点数、已掌握知识点数、练习题量、平均正确率、
     * 近 7 天学习时长与连续学习天数。
     * 平均正确率按记录 accuracy 均值换算为百分制并保留一位小数；weeklyHours 只累计含今天
     * 在内近 7 天记录的耗时并换算为小时（一位小数）；streakDays 为截至今天（今天未学则
     * 截至昨天）的连续有学习记录天数；masteredKnowledge 为综合掌握度达到 60 的知识点数。
     * 无记录且无能力画像时各项为 0。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @return 学习概览汇总
     */
    com.shiyu.ai.education.implementation.web.dto.OverviewResponse getOverview(
            ActorContext actor, Long studentId);

    /**
     * 列出综合掌握度低于 60 的薄弱知识点，按掌握度从低到高排序。
     * 结果只含知识点标识与掌握度，知识点名称未填充（为 null）。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @return 薄弱知识点列表，最薄弱的在前；无薄弱点时为空列表
     */
    java.util.List<com.shiyu.ai.education.implementation.web.dto.WeakPointResponse> getWeakPoints(
            ActorContext actor, Long studentId);

    /**
     * 统计含今天在内近 7 天每天的学习记录条数，无记录的日期补 0。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @return 日期序列（由远及近）及与之逐日对应的记录条数
     */
    com.shiyu.ai.education.implementation.web.dto.TrendResponse getTrend(
            ActorContext actor, Long studentId);
}
