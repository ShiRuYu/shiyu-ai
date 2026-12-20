package com.shiyu.ai.knowledge.implementation.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 知识图谱中一条有向边的目标端：记录目标知识点、关系类型与权重；
 * 源端知识点由持有该边的 {@link GraphNode} 表示。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class GraphEdge implements Serializable {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 目标知识点标识。
     */
    private Long targetId;

    /**
     * 关系类型：前置、后续、包含、相关、相似或属于。
     */
    private RelationType type;

    /**
     * 关系权重，创建关系时未指定则为 1.0。
     */
    private Double weight;
}
