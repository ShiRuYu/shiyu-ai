package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;
import com.shiyu.ai.knowledge.implementation.domain.DocumentLifecycleStatus;
import com.shiyu.ai.knowledge.implementation.domain.DocumentParseStatus;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 文档的不可变版本：每次发布或重新入库生成一个新版本，保存该版的标题、正文、
 * 原文件定位与校验和；切片挂在版本上，文档以 currentVersionId 指向生效版本。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class KnowledgeDocumentVersionBO extends TenantModel {
    /**
     * 版本主键。
     */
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
     * 版本号，在同一文档内递增。
     */
    private Integer versionNo;
    /**
     * 该版本的文档标题。
     */
    private String title;
    /**
     * 该版本的正文文本。
     */
    private String content;
    /**
     * 该版本原文件所在存储服务的提供方标识。
     */
    private String storageProvider;
    /**
     * 该版本原文件在存储服务中的对象标识。
     */
    private Long storageObjectId;
    /**
     * 该版本原文件在对象存储中的键。
     */
    private String objectKey;
    /**
     * 该版本原文件的 MIME 类型。
     */
    private String mimeType;
    /**
     * 该版本原文件大小（字节）。
     */
    private Long fileSize;
    /**
     * 该版本原文件的内容校验和。
     */
    private String checksum;
    /**
     * 该版本的生命周期状态：草稿、审核中、已发布或已归档。
     */
    private DocumentLifecycleStatus lifecycleStatus;
    /**
     * 该版本的解析状态：待解析、解析完成或解析失败。
     */
    private DocumentParseStatus parseStatus;
    /**
     * 该版本切片向量化所用的嵌入配置档案，取自所属空间的 embeddingProfile。
     */
    private String modelProfile;
    /**
     * 该版本发布时间，未发布时为空。
     */
    private LocalDateTime publishedAt;
}
