package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.web.dto.CourseProgressResponse;
import com.shiyu.ai.education.implementation.web.dto.CourseResponse;
import com.shiyu.ai.education.implementation.web.request.CourseRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 课程服务：维护课程基本信息（学科、年级、教材、授课教师、总课时），供按学科/年级检索与分页浏览。
 * 状态未填时默认 1；更新时状态未填则保留原值。
 */
public interface CourseService {

    /**
     * 按标识读取单个课程。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 课程标识
     * @return 课程详情；不存在或不在本租户时为 null
     */
    CourseResponse getById(ActorContext actor, Long id);

    /**
     * 列出某学科编码下的全部课程，不分页。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param subjectCode 学科编码
     * @return 该学科的课程列表，无匹配时为空列表
     */
    List<CourseResponse> listBySubjectCode(ActorContext actor, String subjectCode);

    /**
     * 列出某年级的全部课程，不分页。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param grade 年级
     * @return 该年级的课程列表，无匹配时为空列表
     */
    List<CourseResponse> listByGrade(ActorContext actor, Integer grade);

    /**
     * 分页列出本租户课程。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param pageNum 页码
     * @param pageSize 每页条数
     * @return 当前页课程及总条数
     */
    PageData<CourseResponse> page(ActorContext actor, int pageNum, int pageSize);

    /**
     * 新建课程并落库，状态未填时默认 1。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param course 课程字段，含 name、subjectCode、grade、description、coverUrl、textbookId、teacherId、totalHours、status
     * @return 落库后的课程，含生成的标识
     */
    CourseResponse create(ActorContext actor, CourseRequest course);

    /**
     * 读取某学生某课程的学习进度，按小节掌握情况现算。
     * 总小节数为课程下状态为 1 的章节中状态为 1 的小节数；小节挂载了状态为 1 的知识点
     * 且这些知识点的综合掌握度全部达到 60（非薄弱线）时，该小节计为已完成，
     * 未挂载知识点的小节无法判定完成、不计入已完成。进度为已完成/总小节的百分比
     * （0-100，保留一位小数），无小节时为 0。课程不存在时课程名为空、各项为 0。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param courseId 课程标识
     * @param studentId 学生标识
     * @return 课程名、已完成/总小节数与百分比进度
     */
    CourseProgressResponse getProgress(ActorContext actor, Long courseId, Long studentId);

    /**
     * 开始学习某课程：为该学生落一条 LEARN 学习记录作为开课标记并返回课程详情。
     * 幂等：同一学生同一课程重复调用只保留一条标记记录，不重复建。
     * 课程不存在、学生不存在或状态不为 1 时抛业务异常且不落记录。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param courseId 课程标识
     * @param studentId 学生标识
     * @return 课程详情
     */
    CourseResponse startLearning(ActorContext actor, Long courseId, Long studentId);

    /**
     * 按请求中的标识覆盖更新课程字段；状态未填时保留原值。
     * 课程不存在时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param course 课程字段，id 指定待更新课程
     */
    void update(ActorContext actor, CourseRequest course);

    /**
     * 按标识删除课程并级联清理其章节、小节与知识点关联；
     * 课程不存在或已有学生开课记录时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 待删除的课程标识
     */
    void deleteById(ActorContext actor, Long id);
}
