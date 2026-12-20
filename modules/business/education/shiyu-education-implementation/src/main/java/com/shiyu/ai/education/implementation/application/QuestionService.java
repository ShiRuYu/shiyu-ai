package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.web.dto.QuestionResponse;
import com.shiyu.ai.education.implementation.web.request.QuestionRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 题库服务：维护题目（题型、用途、学科、年级、难度、能力维度、题干、选项、答案、解析、标签）。
 * 用途分公开练习（PRACTICE）与考试保密（EXAM_PRIVATE），创建后不可更改；状态未填时默认 1。
 */
public interface QuestionService {

    /**
     * 按标识读取单道题目。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 题目标识
     * @return 题目详情；不存在或不在本租户时为 null
     */
    QuestionResponse getById(ActorContext actor, Long id);

    /**
     * 按题目编码读取单道题目。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param code 题目编码
     * @return 题目详情；不存在或不在本租户时为 null
     */
    QuestionResponse getByCode(ActorContext actor, String code);

    /**
     * 分页列出本租户题目。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param pageNum 页码
     * @param pageSize 每页条数
     * @return 当前页题目及总条数
     */
    PageData<QuestionResponse> page(ActorContext actor, int pageNum, int pageSize);

    /**
     * 列出同时匹配学科与年级的题目，不分页。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param subjectCode 学科编码
     * @param grade 年级
     * @return 匹配的题目列表，无匹配时为空列表
     */
    List<QuestionResponse> listBySubjectAndGrade(
            ActorContext actor, String subjectCode, Integer grade);

    /**
     * 列出指定难度的题目，不分页。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param difficulty 难度等级
     * @return 该难度的题目列表，无匹配时为空列表
     */
    List<QuestionResponse> listByDifficulty(ActorContext actor, Integer difficulty);

    /**
     * 列出真正关联了该知识点的题目，不以同类题替代；知识点下无题时返回空列表。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param knowledgeId 知识点标识
     * @return 关联该知识点的题目列表
     */
    List<QuestionResponse> listByKnowledgeId(ActorContext actor, Long knowledgeId);

    /**
     * 按题型编码列出题目（CHOICE/FILL/SOLVE/JUDGE/ESSAY/EXPERIMENT）。
     * 编码无法解析时直接返回空列表，不抛错。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param type 题型编码
     * @return 该题型的题目列表，编码无效或无匹配时为空列表
     */
    List<QuestionResponse> listByType(ActorContext actor, String type);

    /**
     * 新建题目并落库。题型编码无效时抛业务异常；用途未填默认公开练习，
     * 用途编码无效同样抛错；状态未填默认 1。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param question 题目字段，含 code、type、purpose、subjectCode、grade、difficulty、abilityDimension、title、options、answer、analysis、tags、status
     * @return 落库后的题目，含生成的标识
     */
    QuestionResponse create(ActorContext actor, QuestionRequest question);

    /**
     * 覆盖更新题目字段；状态未填时保留原值。
     * 试图变更用途（与原用途不同）时抛业务异常，须另建新题；题目不存在时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param question 题目字段，id 指定待更新题目
     */
    void update(ActorContext actor, QuestionRequest question);

    /**
     * 按标识删除题目并级联清理知识点关联；题目不存在、或已被试卷组成/错题/学习记录/复习任务引用时抛业务异常拒绝删除。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 待删除的题目标识
     */
    void deleteById(ActorContext actor, Long id);

    /**
     * 把题目的被使用次数加一，供组卷或推荐引用时计数。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 题目标识
     */
    void incrementUsedCount(ActorContext actor, Long id);
}
