package com.shiyu.ai.education.implementation.web.dto;

import com.shiyu.ai.education.implementation.domain.model.StudentBO;

import io.github.linpeilie.annotations.AutoMapper;

/**
 * 学生档案响应：学生列表/详情返回前端，由 StudentBO 经 AutoMapper 映射。
 * 不含家长与联系方式等敏感字段。
 *
 * @param id 学生档案标识，教育域内以此标识学生
 * @param userId 绑定的登录账号标识，未绑定为 null
 * @param studentNo 学号
 * @param name 姓名
 * @param gender 性别编码
 * @param grade 年级数值
 * @param gradeLevel 学段名称，如小学/初中
 * @param school 学校名称
 * @param className 班级名称
 */
@AutoMapper(target = StudentBO.class)
public record StudentResponse(
        Long id,
        Long userId,
        String studentNo,
        String name,
        Integer gender,
        Integer grade,
        String gradeLevel,
        String school,
        String className) {}
