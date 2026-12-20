package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeReviewRecordBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * knowledge_review_record 表映射：文档版本的一次审核记录，action 为审核动作编码、comment_text 为审核意见。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("knowledge_review_record")
@AutoMapper(target = KnowledgeReviewRecordBO.class, reverseConvertGenerate = true)
public class KnowledgeReviewRecordDO extends TenantEntity {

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
     * 所属文档版本标识。
     */
    private Long versionId;
    /**
     * 审核动作编码。
     */
    private String action;
    /**
     * 审核意见文本。
     */
    private String commentText;
}
