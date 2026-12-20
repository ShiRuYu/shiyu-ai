package com.shiyu.ai.education.implementation.web.dto;

import com.shiyu.ai.education.implementation.domain.model.TextbookBO;

import io.github.linpeilie.annotations.AutoMapper;

/**
 * 教材响应：教材列表/详情返回前端，由 TextbookBO 经 AutoMapper 同名字段映射。
 *
 * @param id 教材标识
 * @param name 教材名称
 * @param subjectCode 学科编码
 * @param grade 适用年级
 * @param publisher 出版社，可为空
 * @param isbn ISBN，可为空
 */
@AutoMapper(target = TextbookBO.class)
public record TextbookResponse(
        Long id, String name, String subjectCode, Integer grade, String publisher, String isbn) {}
