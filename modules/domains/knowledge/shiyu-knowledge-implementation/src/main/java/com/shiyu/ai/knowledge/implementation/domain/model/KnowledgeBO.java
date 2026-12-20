package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 知识点（知识图谱节点）的领域对象：归属一个知识空间，以编码在空间内唯一标识，
 * 带难度等级、分类与标签；租户标识继承自 TenantModel。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class KnowledgeBO extends TenantModel {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 知识点主键。
     */
    private Long id;
    /**
     * 所属知识空间标识；为空表示尚未归入默认空间的历史数据。
     */
    private Long spaceId;
    /**
     * 知识点编码，同一知识空间内唯一。
     */
    private String code;
    /**
     * 知识点名称，名称检索与关键词检索均匹配此字段。
     */
    private String name;
    /**
     * 知识点描述，空间内关键词检索同时匹配名称与描述。
     */
    private String description;
    /**
     * 旧版难度值，仅为兼容旧教育数据保留，新代码以 difficultyLevel 为准。
     */
    private Integer difficulty;

    /** 新版统一字段。difficulty 保留用于旧版教育数据兼容，迁移完成后以本字段为准。 */
    private Integer difficultyLevel;

    /**
     * 知识点分类编码，分页与计数可按此精确过滤。
     */
    private String category;
    /**
     * 标签文本，多个标签的分隔方式由写入方约定。
     */
    private String tags;

    /** 启用状态：1 为启用，查询默认只返回启用行。 */
    private Integer status;
}
