package com.shiyu.ai.education.implementation.web.dto;

import com.shiyu.ai.education.implementation.domain.model.CourseBO;

import io.github.linpeilie.annotations.AutoMapper;

/**
 * 课程响应：课程列表/详情返回前端，由 CourseBO 经 AutoMapper 同名字段映射。
 *
 * @param id 课程标识
 * @param name 课程名称
 * @param description 课程介绍，可为空
 * @param subjectCode 学科编码，如 MATH/CHINESE
 * @param grade 适用年级
 * @param textbookId 关联教材标识，可为 null
 * @param teacherId 授课教师标识，可为 null
 * @param coverUrl 封面图地址，可为空
 * @param totalHours 总课时
 * @param status 状态：1 启用，0 停用
 */
@AutoMapper(target = CourseBO.class)
public record CourseResponse(
        Long id,
        String name,
        String description,
        String subjectCode,
        Integer grade,
        Long textbookId,
        Long teacherId,
        String coverUrl,
        Integer totalHours,
        Integer status) {}
