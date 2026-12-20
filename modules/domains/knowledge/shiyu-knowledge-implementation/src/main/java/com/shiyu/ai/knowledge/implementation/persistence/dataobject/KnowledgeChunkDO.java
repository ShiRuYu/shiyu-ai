package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeChunkBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * vector_knowledge_chunk 表映射：文档版本切分出的文本块，含向量（embedding 文本与二进制、模型、维度）及页码、小节路径、字符偏移等定位信息。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("vector_knowledge_chunk")
@AutoMapper(target = KnowledgeChunkBO.class, reverseConvertGenerate = true)
public class KnowledgeChunkDO extends TenantEntity {

    /**
     * 主键标识，自增生成。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属文档标识。
     */
    private Long documentId;

    /**
     * 所属知识空间标识。
     */
    private Long spaceId;

    /**
     * 所属文档版本标识。
     */
    private Long versionId;

    /**
     * 分块文本内容。
     */
    private String content;

    /**
     * 向量文本表示。
     */
    private String embedding;

    /**
     * 向量二进制表示。
     */
    private byte[] embeddingBinary;

    /**
     * 生成向量所用的嵌入模型。
     */
    private String embeddingModel;

    /**
     * 向量维度。
     */
    private Integer embeddingDimension;

    /**
     * 分块元数据。
     */
    private String metadata;

    /**
     * 分块在文档版本内的序号。
     */
    private Integer chunkIndex;

    /**
     * 分块所在页码。
     */
    private Integer pageNumber;

    /**
     * 分块所在小节路径。
     */
    private String sectionPath;

    /**
     * 分块在原文中的起始字符偏移。
     */
    private Integer startOffset;

    /**
     * 分块在原文中的结束字符偏移。
     */
    private Integer endOffset;

    /**
     * 分块令牌数量。
     */
    private Integer tokenCount;
}
