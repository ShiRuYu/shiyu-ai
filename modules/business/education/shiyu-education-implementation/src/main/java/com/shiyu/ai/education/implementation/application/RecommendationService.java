package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.education.implementation.web.dto.*;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 个性化推荐服务：以综合掌握度低于 60 的薄弱知识点为核心信号，
 * 推荐知识点、练习题、学习资源与到期复习任务，并可聚合成混合推荐。
 * 无薄弱点时各推荐返回空列表，不拿无关内容充数。
 */
public interface RecommendationService {

    /**
     * 推荐薄弱知识点：取掌握度低于 60 的知识点，按掌握度升序截取前 topK 个。
     * 推荐分按 100 减掌握度计算，越薄弱分越高；知识点名称未填充（为 null）。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @param topK 最多返回条数
     * @return 薄弱知识点推荐，最薄弱的在前
     */
    List<KnowledgeRecommendResponse> recommendKnowledge(
            ActorContext actor, Long studentId, int topK);

    /**
     * 基于薄弱知识点推荐练习题：按掌握度从低到高逐个知识点取其关联题目，凑满 count 道为止。
     * 目标难度随掌握度分档（低于 40 取难度 1，否则难度 2），同知识点内按难度接近程度排序；
     * 某知识点下无关联题时跳过，不用其他知识点的题替代。无薄弱点时返回空列表。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @param count 最多返回题数
     * @return 推荐题目列表
     */
    List<QuestionRecommendResponse> recommendQuestions(
            ActorContext actor, Long studentId, int count);

    /**
     * 基于薄弱知识点推荐学习资源：只推荐与薄弱知识点有启用关联、
     * 且年级与学生一致、学科与知识点类目一致的资源，按掌握度升序、关联排序、资源与知识点标识依次排序并去重。
     * 学生不存在、未启用或无年级，以及任一前置数据为空时，返回空列表。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @param topK 最多返回条数，须为正数
     * @return 推荐资源列表
     */
    List<ResourceRecommendResponse> recommendResources(
            ActorContext actor, Long studentId, int topK);

    /**
     * 推荐复习任务：取该学生今日到期的复习任务并截取前 count 条。
     * 结果以题目推荐结构承载，但只填知识点标识与复习标记，题目标题、题型、难度均为空。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @param count 最多返回条数
     * @return 今日复习任务推荐列表
     */
    List<QuestionRecommendResponse> recommendReviewTasks(
            ActorContext actor, Long studentId, int count);

    /**
     * 混合推荐：聚合薄弱知识点（前 5）、练习题（前 10）、学习资源（前 5）与复习任务（前 5），
     * 并附调用方给出的综合学习建议与生成时间戳。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @param overallAdvice 综合学习建议原文，原样透传到结果
     * @return 四类推荐与综合建议的聚合结果
     */
    HybridRecommendResponse hybridRecommend(
            ActorContext actor, Long studentId, String overallAdvice);

    /**
     * 列出该学生全部薄弱知识点（掌握度低于 60）的标识，不排序、不截断。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @return 薄弱知识点标识列表，无薄弱点时为空列表
     */
    List<Long> getWeakKnowledgeIds(ActorContext actor, Long studentId);
}
