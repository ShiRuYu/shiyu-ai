package com.shiyu.ai.knowledge.contract.model;

import java.util.List;
import java.io.Serializable;

/**
 * 知识文档的跨域传输视图：随知识点详情一并返回的关联文档摘要。
 *
 * @param id 文档标识
 * @param title 文档标题
 * @param content 文档正文（或摘要，取决于查询口径）
 * @param docType 文档类型编码，如 pdf、markdown
 * @param source 文档来源说明
 * @param knowledgeIds 文档关联的知识点标识列表
 */
public record KnowledgeDocumentDTO(
        Long id,
        String title,
        String content,
        String docType,
        String source,
        List<Long> knowledgeIds) implements Serializable {}
