package com.shiyu.ai.knowledge.contract.model;

import java.util.List;
import java.io.Serializable;

/**
 * 知识点详情视图：知识点本体加上下级关系与关联文档，供图谱与详情页展示。
 *
 * @param id 知识点标识
 * @param code 知识点业务编码
 * @param name 知识点名称
 * @param description 知识点说明
 * @param difficulty 难度等级数值，未评级时可空
 * @param category 所属分类
 * @param tags 标签串（分隔符由写入方约定）
 * @param parentIds 直接前置知识点标识列表
 * @param childIds 直接后继知识点标识列表
 * @param documents 关联文档列表
 */
public record KnowledgeResponse(
        Long id,
        String code,
        String name,
        String description,
        Integer difficulty,
        String category,
        String tags,
        List<Long> parentIds,
        List<Long> childIds,
        List<KnowledgeDocumentDTO> documents) implements Serializable {}
