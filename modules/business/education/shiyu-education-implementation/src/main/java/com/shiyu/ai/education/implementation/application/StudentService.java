package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.web.dto.StudentResponse;
import com.shiyu.ai.education.implementation.web.request.StudentRequest;
import com.shiyu.ai.kernel.context.ActorContext;

/**
 * 学生档案服务：维护学生与登录用户的绑定及年级、学校、班级等档案信息。
 * 新建时租户取自调用方上下文；状态未填时默认 1，更新时状态未填保留原值。
 */
public interface StudentService {

    /**
     * 按学生标识读取档案。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 学生标识
     * @return 学生档案；不存在或不在本租户时为 null
     */
    StudentResponse getById(ActorContext actor, Long id);

    /**
     * 按登录用户标识反查其学生档案，供登录后定位学生身份。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param userId 登录用户标识
     * @return 学生档案；该用户未建档时为 null
     */
    StudentResponse getByUserId(ActorContext actor, Long userId);

    /**
     * 新建学生档案并落库，租户取自调用方上下文，状态未填时默认 1。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param student 档案字段，含 name、userId、studentNo、grade、gradeLevel、school、className、status
     * @return 落库后的学生档案，含生成的标识
     */
    StudentResponse create(ActorContext actor, StudentRequest student);

    /**
     * 分页列出本租户学生档案。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param pageNum 页码
     * @param pageSize 每页条数
     * @return 当前页学生档案及总条数
     */
    PageData<StudentResponse> page(ActorContext actor, int pageNum, int pageSize);

    /**
     * 按请求中的标识覆盖更新档案字段；状态未填时保留原值。
     * 学生不存在时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param student 档案字段，id 指定待更新学生
     */
    void update(ActorContext actor, StudentRequest student);

    /**
     * 按标识删除学生档案；学生不存在、或已有学习记录/能力值等学习数据时抛业务异常拒绝删除。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 待删除的学生标识
     */
    void deleteById(ActorContext actor, Long id);
}
