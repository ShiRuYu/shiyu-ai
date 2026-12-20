package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * knowledge_space 表映射：知识空间，含编码/领域、访问与审核模式、难度量表、嵌入/重排配置、分块策略与 active_index_version 生效索引版本。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("knowledge_space")
@AutoMapper(target = KnowledgeSpaceBO.class, reverseConvertGenerate = true)
public class KnowledgeSpaceDO extends TenantEntity {

    /**
     * 主键标识，自增生成。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 空间编码，租户内按编码定位。
     */
    private String code;

    /** 知识领域编码。 */
    private String domainCode;

    /**
     * 空间名称。
     */
    private String name;
    /**
     * 空间描述。
     */
    private String description;
    /**
     * 空间访问模式编码。
     */
    private String accessMode;
    /**
     * 空间审核模式编码。
     */
    private String reviewMode;
    /**
     * 空间绑定模式编码。
     */
    private String bindingMode;
    /**
     * 空间使用的难度量表标识。
     */
    private Long difficultyScaleId;
    /**
     * 嵌入模型配置档案。
     */
    private String embeddingProfile;
    /**
     * 重排模型配置档案。
     */
    private String rerankProfile;
    /**
     * 分块策略编码。
     */
    private String chunkStrategy;
    /**
     * 分块大小。
     */
    private Integer chunkSize;
    /**
     * 相邻分块重叠大小。
     */
    private Integer chunkOverlap;
    /**
     * 当前生效索引版本。
     */
    private Long activeIndexVersion;
}
