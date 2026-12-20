package com.shiyu.ai.knowledge.contract.model;

/**
 * 检索命中的引用溯源：定位到具体文档版本与分块，供回答标注出处、前端跳转原文。
 * 除 citationId 外各标识按来源可空（知识点条目无 documentId/chunkId 等）。
 *
 * @param citationId 引用标识，回答内引用标记与本条对应
 * @param spaceId 所属知识空间标识
 * @param knowledgeId 命中的知识点标识，文档分块命中时可空
 * @param documentId 来源文档标识
 * @param documentVersionId 来源文档版本标识，锁定引用时的版本
 * @param chunkId 来源分块标识
 * @param title 文档或知识点标题
 * @param pageNumber 原文页码，无分页概念时可空
 * @param sectionPath 章节路径，如「第一章/第二节」，无章节结构时可空
 * @param excerpt 引用摘录原文片段
 */
public record KnowledgeCitation(
        String citationId,
        Long spaceId,
        Long knowledgeId,
        Long documentId,
        Long documentVersionId,
        Long chunkId,
        String title,
        Integer pageNumber,
        String sectionPath,
        String excerpt) {}
