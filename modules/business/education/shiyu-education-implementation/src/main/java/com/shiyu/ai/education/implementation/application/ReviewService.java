package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.education.implementation.web.dto.ReviewTaskResponse;
import com.shiyu.ai.education.implementation.web.request.ReviewRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 复习任务服务：按遗忘曲线节奏维护每个学生每个知识点的复习排期与完成情况。
 * 状态编码：0 待复习、1 复习中、2 已完成、3 未通过、4 已过期。
 */
public interface ReviewService {

    /**
     * 按标识读取单个复习任务。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 复习任务标识
     * @return 任务详情；不存在或不在本租户时为 null
     */
    ReviewTaskResponse getById(ActorContext actor, Long id);

    /**
     * 列出某学生今日到期的复习任务（复习日期为今天），按复习轮次排序，不限状态。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @return 今日复习任务列表，今日无任务时为空列表
     */
    List<ReviewTaskResponse> listTodayTasks(ActorContext actor, Long studentId);

    /**
     * 列出某学生指定状态的复习任务，如只看待复习或已完成。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @param status 状态编码（0 待复习、1 复习中、2 已完成、3 未通过、4 已过期）
     * @return 匹配状态的任务列表，无匹配时为空列表
     */
    List<ReviewTaskResponse> listByStudentAndStatus(
            ActorContext actor, Long studentId, Integer status);

    /**
     * 列出某学生在单个知识点上的全部复习任务，用于回溯该知识点的复习轮次。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @param knowledgeId 知识点标识
     * @return 该知识点的复习任务列表，无任务时为空列表
     */
    List<ReviewTaskResponse> listByStudentAndKnowledge(
            ActorContext actor, Long studentId, Long knowledgeId);

    /**
     * 新建复习任务，幂等去重：同租户同学生同知识点同复习日期已有任务时不新增，
     * 直接返回已存任务。复习日期未填默认今天，轮次未填默认第 1 轮，状态未填默认待复习（0）。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param request 任务字段，含 studentId、knowledgeId、reviewDate、reviewRound、status、resultScore、completedAt
     * @return 落库后的复习任务（含生成的标识）；去重命中时为已存任务
     */
    ReviewTaskResponse create(ActorContext actor, ReviewRequest request);

    /**
     * 部分更新复习任务：仅覆盖请求中非空的字段，未填字段保留原值。
     * 任务不存在时抛 ServiceException（复习任务不存在）。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param request 任务字段，id 指定待更新任务
     */
    void update(ActorContext actor, ReviewRequest request);

    /**
     * 标记复习任务完成：状态置为已完成（2），写入本次得分并记录完成时间为当前时刻。
     * 任务不存在时静默返回；不自动生成下一轮复习任务。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 复习任务标识
     * @param resultScore 本次复习得分，可为 null
     */
    void complete(ActorContext actor, Long id, Double resultScore);

    /**
     * 按标识删除复习任务；任务不存在时抛 ServiceException（复习任务不存在）。
     * 复习任务是叶子记录，无下级组成且无其他表以其标识引用，故不级联、不拒绝，直接删除。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 待删除的复习任务标识
     */
    void delete(ActorContext actor, Long id);
}
