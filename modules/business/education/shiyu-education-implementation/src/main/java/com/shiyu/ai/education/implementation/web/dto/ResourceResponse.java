package com.shiyu.ai.education.implementation.web.dto;

import com.shiyu.ai.education.implementation.domain.model.ResourceBO;

import io.github.linpeilie.annotations.AutoMapper;

/**
 * 学习资源响应：资源列表/详情返回前端，由 ResourceBO 经 AutoMapper 同名字段映射。
 *
 * @param id 资源标识
 * @param name 资源名称
 * @param type 资源类型编码，如视频/文档
 * @param url 资源地址
 * @param subjectCode 学科编码
 * @param grade 适用年级
 * @param difficulty 难度等级
 * @param coverUrl 封面图地址，可为空
 * @param description 资源介绍，可为空
 * @param viewCount 浏览次数
 */
@AutoMapper(target = ResourceBO.class)
public record ResourceResponse(
        Long id,
        String name,
        String type,
        String url,
        String subjectCode,
        Integer grade,
        Integer difficulty,
        String coverUrl,
        String description,
        Long viewCount) {}
