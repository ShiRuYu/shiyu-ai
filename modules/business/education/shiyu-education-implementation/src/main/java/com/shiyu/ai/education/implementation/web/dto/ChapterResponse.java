package com.shiyu.ai.education.implementation.web.dto;

import com.shiyu.ai.education.implementation.domain.model.ChapterBO;

import io.github.linpeilie.annotations.AutoMapper;

import java.util.List;

/**
 * 章节响应：教材章节树的节点，章节服务递归组装 children 后返回前端树形展示；
 * 由 ChapterBO 经 AutoMapper 同名字段映射。
 *
 * @param id 章节标识
 * @param textbookId 所属教材标识
 * @param parentId 父章节标识，顶层章节为 null 或 0
 * @param name 章节名称
 * @param chapterOrder 同级排序号，升序展示
 * @param children 子章节列表，叶子章节为空列表；列表接口不组装时可为 null
 */
@AutoMapper(target = ChapterBO.class)
public record ChapterResponse(
        Long id,
        Long textbookId,
        Long parentId,
        String name,
        Integer chapterOrder,
        List<ChapterResponse> children) {}
