package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * knowledge_document 表映射：知识文档主记录，current_version_id 指向当前版本，含生命周期/解析状态与对象存储定位（provider、object_key、校验和）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("knowledge_document")
@AutoMapper(target = KnowledgeDocumentBO.class, reverseConvertGenerate = true)
public class KnowledgeDocumentDO extends TenantEntity {

    /**
     * 主键标识，自增生成。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属知识空间标识。
     */
    private Long spaceId;
    /**
     * 当前生效版本标识。
     */
    private Long currentVersionId;
    /**
     * 文档标题。
     */
    private String title;
    /**
     * 文档正文内容。
     */
    private String content;
    /**
     * 文档类型编码。
     */
    private String docType;
    /**
     * 文档来源。
     */
    private String source;
    /**
     * 文档作者。
     */
    private String author;
    /**
     * 生命周期状态编码。
     */
    private String lifecycleStatus;
    /**
     * 解析状态编码。
     */
    private String parseStatus;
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
}
