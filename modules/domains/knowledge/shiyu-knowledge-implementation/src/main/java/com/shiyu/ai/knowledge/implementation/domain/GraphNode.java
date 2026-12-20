package com.shiyu.ai.knowledge.implementation.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 知识图谱节点，对应一个知识点：除名称、编码外，按关系类型预先分好
 * 父级（前置/包含方）、子级（后续）与相关知识点标识，并保留全部出边。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("serial")
public class GraphNode implements Serializable {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 知识点标识。
     */
    private Long id;

    /**
     * 知识点名称。
     */
    private String name;

    /**
     * 知识点编码，同一知识空间内唯一。
     */
    private String code;

    /**
     * 父级知识点标识：以本节点为源端的前置（PRE）与包含（INCLUDE）关系的目标端。
     */
    private List<Long> parentIds;

    /**
     * 子级知识点标识：后续（NEXT）关系的目标端，以及前置关系的源端。
     */
    private List<Long> childIds;

    /**
     * 相关知识点标识：相关（RELATED）、相似（SIMILAR）、属于（BELONG）关系的目标端。
     */
    private List<Long> relatedIds;

    /**
     * 本节点的全部出边，含目标、关系类型与权重。
     */
    private List<GraphEdge> edges;

    /**
     * 创建尚无任何关系的图谱节点，父级、子级、相关标识与出边均初始化为空列表。
     *
     * @param id 知识点标识
     * @param name 知识点名称
     * @param code 知识点编码
     * @return 关系集合为空的新节点
     */
    public static GraphNode of(Long id, String name, String code) {
        return GraphNode.builder()
                .id(id)
                .name(name)
                .code(code)
                .parentIds(new ArrayList<>())
                .childIds(new ArrayList<>())
                .relatedIds(new ArrayList<>())
                .edges(new ArrayList<>())
                .build();
    }
}
