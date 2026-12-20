package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.ResourceKnowledgeBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * {@code edu_resource_knowledge} 行：学习资源与知识点的关联，无独立主键。
 * resourceId + knowledgeId 构成关联，sortOrder 为资源在该知识点下的推荐排序号。
 */
@Data
@Table("edu_resource_knowledge")
@EqualsAndHashCode(callSuper = true)
@AutoMapper(target = ResourceKnowledgeBO.class, reverseConvertGenerate = true)
public class ResourceKnowledgeDO extends TenantEntity {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 资源标识，关联 edu_resource，与 knowledgeId 构成关联。
     */
    private Long resourceId;
    /**
     * 知识点标识，与 resourceId 构成关联。
     */
    private Long knowledgeId;
    /**
     * 资源在该知识点下的推荐排序号。
     */
    private Integer sortOrder;
}
