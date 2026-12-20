package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.KnowledgeTextbookBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * {@code edu_knowledge_textbook} 行：知识点在教材中的出处定位。
 * knowledgeId + textbookId + chapterId 三元组把知识点锚定到某教材的某章节，
 * 供按章节或按知识点双向查询。
 */
@Data
@Table("edu_knowledge_textbook")
@EqualsAndHashCode(callSuper = true)
@AutoMapper(target = KnowledgeTextbookBO.class, reverseConvertGenerate = true)
public class KnowledgeTextbookDO extends TenantEntity {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 主键（自增），一条知识点出处定位记录的标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 知识点标识，与 textbookId、chapterId 共同定位出处。
     */
    private Long knowledgeId;
    /**
     * 教材标识，知识点出处所在教材。
     */
    private Long textbookId;
    /**
     * 知识点所在的教材章节标识，关联 edu_chapter，可为空（未定位到具体章节）。
     */
    private Long chapterId;
}
