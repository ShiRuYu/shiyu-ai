package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;
import com.shiyu.ai.knowledge.implementation.domain.DocumentLifecycleStatus;
import com.shiyu.ai.knowledge.implementation.domain.DocumentParseStatus;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 知识文档：归属一个知识空间，保存标题、正文与来源信息，并以 currentVersionId
 * 指向当前生效的不可变版本；生命周期与解析状态分别由两个枚举字段跟踪。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class KnowledgeDocumentBO extends TenantModel {

    /**
     * 文档主键。
     */
    private Long id;
    /**
     * 所属知识空间标识；为空表示尚未归入默认空间的历史数据。
     */
    private Long spaceId;
    /**
     * 当前生效的文档版本标识，未发布版本时为空。
     */
    private Long currentVersionId;
    /**
     * 文档标题，空间分页可按标题关键词模糊过滤。
     */
    private String title;
    /**
     * 文档正文文本，关键词检索同时匹配标题与正文。
     */
    private String content;
    /**
     * 文档类型，上传时取原文件扩展名。
     */
    private String docType;
    /**
     * 文档来源渠道，如 UPLOAD 表示用户上传。
     */
    private String source;
    /**
     * 文档作者。
     */
    private String author;
    /**
     * 生命周期状态：草稿、审核中、已发布或已归档。
     */
    private DocumentLifecycleStatus lifecycleStatus;
    /**
     * 解析状态：待解析、解析完成或解析失败。
     */
    private DocumentParseStatus parseStatus;
    /**
     * 原文件所在存储服务的提供方标识。
     */
    private String storageProvider;
    /**
     * 原文件在存储服务中的对象标识。
     */
    private Long storageObjectId;
    /**
     * 原文件在对象存储中的键。
     */
    private String objectKey;
    /**
     * 原文件的 MIME 类型。
     */
    private String mimeType;
    /**
     * 原文件大小（字节）。
     */
    private Long fileSize;
    /**
     * 原文件内容校验和，同一空间内据此识别重复上传。
     */
    private String checksum;

    /** 启用状态：1 为启用。 */
    private Integer status;
}
