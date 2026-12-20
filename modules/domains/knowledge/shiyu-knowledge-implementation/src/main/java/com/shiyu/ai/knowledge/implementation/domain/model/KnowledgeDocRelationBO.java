package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;
import com.shiyu.ai.knowledge.implementation.domain.KnowledgeDocRelationType;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.time.LocalDateTime;

/**
 * 文档与知识点之间的关联：某篇文档以何种方式（来源、支撑、讲解、主要来源、
 * 参考、相关）关联到某个知识点；与文档间关系 KnowledgeDocumentRelationBO 区分。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class KnowledgeDocRelationBO extends TenantModel {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 关联主键。
     */
    private Long id;
    /**
     * 所属知识空间标识；为空表示尚未归入默认空间的历史数据。
     */
    private Long spaceId;
    /**
     * 文档标识。
     */
    private Long docId;
    /**
     * 知识点标识。
     */
    private Long knowledgeId;
    /**
     * 关联类型：SOURCE、SUPPORTS、EXPLAINS、PRIMARY_SOURCE、REFERENCE 或 RELATED。
     */
    private KnowledgeDocRelationType relationType;
    /**
     * 关联创建时间。
     */
    private LocalDateTime createTime;
}
