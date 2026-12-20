package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.TextbookBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * {@code edu_textbook} 行：一本教材。
 * subjectCode/grade 标识学科与年级，publisher/isbn 为出版社与书号；
 * 教材章节树见 ChapterDO，知识点出处见 KnowledgeTextbookDO。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("edu_textbook")
@AutoMapper(target = TextbookBO.class, reverseConvertGenerate = true)
@SuppressWarnings("serial")
public class TextbookDO extends TenantEntity {

    /**
     * 主键（自增），教材标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 教材名称。
     */
    private String name;
    /**
     * 教材所属学科编码，对应 edu_subject.code。
     */
    private String subjectCode;
    /**
     * 教材适用年级（数值）。
     */
    private Integer grade;
    /**
     * 出版社/版本，如人教版、北师大版；同一学科、年级的多个版本以此区分。
     */
    private String publisher;
    /**
     * 教材 ISBN 书号。
     */
    private String isbn;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
}
