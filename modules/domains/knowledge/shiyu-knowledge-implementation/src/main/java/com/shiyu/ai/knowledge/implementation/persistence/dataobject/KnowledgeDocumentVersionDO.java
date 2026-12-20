package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentVersionBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * knowledge_document_version 表映射：文档的一个版本快照，version_no 递增，含该版标题/正文、存储定位、生命周期/解析状态与发布时间。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("knowledge_document_version")
@AutoMapper(target = KnowledgeDocumentVersionBO.class, reverseConvertGenerate = true)
public class KnowledgeDocumentVersionDO extends TenantEntity {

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
     * 版本序号。
     */
    private Integer versionNo;
    /**
     * 该版本标题。
     */
    private String title;
    /**
     * 该版本正文内容。
     */
    private String content;
    /**
     * 对象存储提供方。
     */
    private String storageProvider;
    /**
     * 对象存储对象标识。
     */
    private Long storageObjectId;
    /**
     * 对象存储键。
     */
    private String objectKey;
    /**
     * 文件 MIME 类型。
     */
    private String mimeType;
    /**
     * 文件大小。
     */
    private Long fileSize;
    /**
     * 内容校验和。
     */
    private String checksum;
    /**
     * 生命周期状态编码。
     */
    private String lifecycleStatus;
    /**
     * 解析状态编码。
     */
    private String parseStatus;
    /**
     * 该版本使用的模型配置档案。
     */
    private String modelProfile;
    /**
     * 发布时间。
     */
    private LocalDateTime publishedAt;
}
