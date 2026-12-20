package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 文档切片：文档某一不可变版本切分出的文本片段，连同其嵌入向量与出处定位
 * （页码、小节路径、字符偏移）一起保存，供向量检索召回后回溯原文。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class KnowledgeChunkBO extends TenantModel {

    /**
     * 切片主键。
     */
    private Long id;
    /**
     * 所属知识文档标识。
     */
    private Long documentId;
    /**
     * 所属知识空间标识；为空表示尚未归入默认空间的历史数据。
     */
    private Long spaceId;
    /**
     * 所属文档版本标识，切片随版本整体替换或复制。
     */
    private Long versionId;
    /**
     * 切片文本内容。
     */
    private String content;
    /**
     * 嵌入向量的文本形式，与 embeddingBinary 二选一或并存由写入方决定。
     */
    private String embedding;
    /**
     * 嵌入向量的二进制形式。
     */
    private byte[] embeddingBinary;
    /**
     * 生成该向量所用的嵌入模型或配置档案标识。
     */
    private String embeddingModel;
    /**
     * 嵌入向量维度。
     */
    private Integer embeddingDimension;
    /**
     * 切片元数据的 JSON 文本，如标题、来源等附加信息。
     */
    private String metadata;
    /**
     * 切片在所属版本内的顺序号，从 0 起，版本内查询按此升序。
     */
    private Integer chunkIndex;
    /**
     * 切片在原文档中的页码，无分页概念时为空。
     */
    private Integer pageNumber;
    /**
     * 切片所在小节的层级路径，如「第一章/第二节」。
     */
    private String sectionPath;
    /**
     * 切片在原文中的起始字符偏移。
     */
    private Integer startOffset;
    /**
     * 切片在原文中的结束字符偏移。
     */
    private Integer endOffset;
    /**
     * 切片文本的估算 token 数，至少为 1。
     */
    private Integer tokenCount;

    /** 启用状态：1 为启用。 */
    private Integer status;
}
