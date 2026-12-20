package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.web.dto.SubjectResponse;
import com.shiyu.ai.education.implementation.web.request.SubjectRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 学科服务：维护学科字典（编码、名称、适用学段、图标、排序），
 * 供课程、教材、题目等按学科编码引用。状态未填时默认 1。
 */
public interface SubjectService {

    /**
     * 按标识读取单个学科。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 学科标识
     * @return 学科详情；不存在或不在本租户时为 null
     */
    SubjectResponse getById(ActorContext actor, Long id);

    /**
     * 按学科编码读取学科，编码即其他业务引用的 subjectCode。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param code 学科编码
     * @return 学科详情；不存在或不在本租户时为 null
     */
    SubjectResponse getByCode(ActorContext actor, String code);

    /**
     * 分页列出本租户学科。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param pageNum 页码
     * @param pageSize 每页条数
     * @return 当前页学科及总条数
     */
    PageData<SubjectResponse> page(ActorContext actor, int pageNum, int pageSize);

    /**
     * 列出某学段下的全部学科，不分页。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param gradeLevel 学段标识
     * @return 该学段的学科列表，无匹配时为空列表
     */
    List<SubjectResponse> listByGradeLevel(ActorContext actor, String gradeLevel);

    /**
     * 新建学科并落库，状态未填时默认 1。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param subject 学科字段，含 code、name、gradeLevel、icon、sortOrder、status
     * @return 落库后的学科，含生成的标识
     */
    SubjectResponse create(ActorContext actor, SubjectRequest subject);

    /**
     * 按请求中的标识覆盖更新学科字段；状态未填时保留原值。
     * 学科不存在时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param subject 学科字段，id 指定待更新学科
     */
    void update(ActorContext actor, SubjectRequest subject);

    /**
     * 按标识删除学科；学科不存在、或其编码仍被课程/教材/题目/资源/考试引用时抛业务异常拒绝删除。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 待删除的学科标识
     */
    void deleteById(ActorContext actor, Long id);
}
