package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 知识空间：租户内隔离知识点、文档与切片的容器，同时承载该空间的访问模式、
 * 审核与绑定策略、难度量表引用，以及嵌入/重排配置档案与切片策略。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class KnowledgeSpaceBO extends TenantModel {
    /**
     * 知识空间主键。
     */
    private Long id;
    /**
     * 空间编码。
     */
    private String code;

    /** 知识领域编码。 */
    private String domainCode;

    /**
     * 空间名称。
     */
    private String name;
    /**
     * 空间说明。
     */
    private String description;
    /**
     * 访问模式：PRIVATE 仅成员可见，TENANT 租户内成员均可查看。
     */
    private String accessMode;
    /**
     * 文档审核模式：DIRECT 直接发布，OPTIONAL 可选审核，REQUIRED 必须审核。
     */
    private String reviewMode;
    /**
     * 文档与知识点绑定模式：OPTIONAL 可选，REQUIRED 入库时必须绑定知识点。
     */
    private String bindingMode;
    /**
     * 本空间采用的难度量表标识，未配置时为空。
     */
    private Long difficultyScaleId;
    /**
     * 本空间切片向量化所用的嵌入配置档案标识。
     */
    private String embeddingProfile;
    /**
     * 本空间检索重排所用的配置档案标识。
     */
    private String rerankProfile;
    /**
     * 切片策略编码，如 HEADING 按标题层级切片。
     */
    private String chunkStrategy;
    /**
     * 单个切片的目标长度。
     */
    private Integer chunkSize;
    /**
     * 相邻切片的重叠长度，避免语义在切口处丢失。
     */
    private Integer chunkOverlap;
    /**
     * 当前生效的检索索引版本，为空或不大于 0 表示尚无可用索引。
     */
    private Long activeIndexVersion;
}
