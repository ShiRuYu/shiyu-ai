package com.shiyu.ai.education.implementation.web.dto;

import com.shiyu.ai.education.implementation.domain.model.SubjectBO;

import io.github.linpeilie.annotations.AutoMapper;

/**
 * 学科响应：学科字典列表返回前端，由 SubjectBO 经 AutoMapper 同名字段映射。
 *
 * @param id 学科标识
 * @param code 学科编码，如 MATH/CHINESE，全局唯一
 * @param name 学科名称
 * @param gradeLevel 适用学段，如小学/初中
 * @param icon 图标标识，前端映射展示
 * @param sortOrder 排序号，升序展示
 */
@AutoMapper(target = SubjectBO.class)
public record SubjectResponse(
        Long id, String code, String name, String gradeLevel, String icon, Integer sortOrder) {}
