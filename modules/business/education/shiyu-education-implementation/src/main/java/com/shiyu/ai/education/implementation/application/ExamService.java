package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.web.dto.ExamResponse;
import com.shiyu.ai.education.implementation.web.request.ExamRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 考试服务：维护考试基本信息（类型、学科、年级、教师、时长、总分、起止时间）。
 * 新建考试一律落为草稿（状态 0）；只有草稿可编辑、可删除，已发布考试改删会被拒绝。
 */
public interface ExamService {

    /**
     * 分页列出本租户考试。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param pageNum 页码
     * @param pageSize 每页条数
     * @return 当前页考试及总条数
     */
    PageData<ExamResponse> page(ActorContext actor, int pageNum, int pageSize);

    /**
     * 按标识读取单个考试。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 考试标识
     * @return 考试详情；不存在或不在本租户时为 null
     */
    ExamResponse getById(ActorContext actor, Long id);

    /**
     * 列出某学科编码下的全部考试，不分页。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param subjectCode 学科编码
     * @return 该学科的考试列表，无匹配时为空列表
     */
    List<ExamResponse> listBySubjectCode(ActorContext actor, String subjectCode);

    /**
     * 列出某教师创建的全部考试，不分页。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param teacherId 教师标识
     * @return 该教师的考试列表，无匹配时为空列表
     */
    List<ExamResponse> listByTeacherId(ActorContext actor, Long teacherId);

    /**
     * 新建考试并落库，状态强制为草稿（0），请求中的状态不生效。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param exam 考试字段，含 name、type、subjectCode、grade、teacherId、durationMin、totalScore、startTime、endTime
     * @return 落库后的考试，含生成的标识
     */
    ExamResponse create(ActorContext actor, ExamRequest exam);

    /**
     * 覆盖更新考试字段，但仅限草稿：非草稿抛业务异常。
     * 考试不存在时抛业务异常；状态字段不在可更新范围内。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param exam 考试字段，id 指定待更新考试
     */
    void update(ActorContext actor, ExamRequest exam);

    /**
     * 删除考试，但仅限草稿：考试不存在或非草稿均抛业务异常；删除时级联清理试卷组成，已有学生作答时拒绝删除。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 待删除的考试标识
     */
    void deleteById(ActorContext actor, Long id);

}
