package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.education.implementation.web.dto.WrongQuestionResponse;
import com.shiyu.ai.education.implementation.web.request.WrongQuestionRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 错题本服务：记录学生答错的题目、其作答与所属知识点，并跟踪后续连续答对次数。
 * correctTimes 为连续答对次数（上限 2，非累计，答错清零）；状态由其推导：
 * 达到 2 为 0 已攻克，否则 1 待攻克。新建时连续答对次数未填默认 0、状态默认 1 待攻克。
 */
public interface WrongQuestionService {

    /**
     * 按标识读取单条错题记录。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 错题记录标识
     * @return 错题记录；不存在或不在本租户时为 null
     */
    WrongQuestionResponse getById(ActorContext actor, Long id);

    /**
     * 列出某学生的全部错题记录，不分页、不限状态。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @return 该学生的错题列表，无错题时为空列表
     */
    List<WrongQuestionResponse> listByStudentId(ActorContext actor, Long studentId);

    /**
     * 按学生与题目定位错题记录，用于判断该题是否已在错题本中。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @param questionId 题目标识
     * @return 错题记录；未收录时为 null
     */
    WrongQuestionResponse getByStudentAndQuestion(
            ActorContext actor, Long studentId, Long questionId);

    /**
     * 新增错题记录，保存学生、题目、知识点与学生作答；
     * 连续答对次数未填默认 0 并钳制到 0-2，状态按次数推导（2 为已攻克 0，否则待攻克 1），
     * 请求中的状态不采纳。不做重复收录校验。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param wrongQuestion 错题字段，含 studentId、questionId、knowledgeId、studentAnswer、correctTimes、status
     * @return 落库后的错题记录，含生成的标识
     */
    WrongQuestionResponse create(ActorContext actor, WrongQuestionRequest wrongQuestion);

    /**
     * 按请求中的标识覆盖更新错题字段；连续答对次数未填按 0、并钳制到 0-2，
     * 状态按次数推导（2 为已攻克 0，否则待攻克 1），请求中的状态不采纳。
     * 记录不存在时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param wrongQuestion 错题字段，id 指定待更新记录
     */
    void update(ActorContext actor, WrongQuestionRequest wrongQuestion);

    /**
     * 按标识删除错题记录，即把该题移出错题本；记录不存在时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 待删除的错题记录标识
     */
    void deleteById(ActorContext actor, Long id);
}
