package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;
import com.shiyu.ai.knowledge.implementation.domain.RelationType;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 知识点之间的有向关系（知识图谱边）：源知识点以某种关系类型指向目标知识点，
 * 带权重；图谱加载时据此构建 GraphNode 的父级、子级与相关标识。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class KnowledgeRelationBO extends TenantModel {

    /**
     * 关系主键。
     */
    private Long id;
    /**
     * 所属知识空间标识；为空表示尚未归入默认空间的历史数据。
     */
    private Long spaceId;
    /**
     * 源知识点标识，关系的发出端。
     */
    private Long sourceId;
    /**
     * 目标知识点标识，关系的指向端。
     */
    private Long targetId;
    /**
     * 关系类型：前置、后续、包含、相关、相似或属于。
     */
    private RelationType relationType;
    /**
     * 关系权重，创建时未指定则为 1.0。
     */
    private Double weight;

    /** 启用状态：1 为启用。 */
    private Integer status;
}
