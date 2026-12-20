package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.ChapterBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * {@code edu_chapter} 行：教材内的一个章节节点。
 * textbookId 指向所属教材，parentId 构成章节树（根章节 parentId=0），
 * chapterOrder 为同级排序号；租户隔离继承自 TenantEntity。
 */
@Data
@Table("edu_chapter")
@EqualsAndHashCode(callSuper = true)
@AutoMapper(target = ChapterBO.class, reverseConvertGenerate = true)
public class ChapterDO extends TenantEntity {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 主键（自增），教材章节节点标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属教材标识，关联 edu_textbook。
     */
    private Long textbookId;
    /**
     * 父章节标识，关联本表 edu_chapter；根章节为 0。
     */
    private Long parentId;
    /**
     * 章节名称。
     */
    private String name;
    /**
     * 同级章节的排序号，升序排列。
     */
    private Integer chapterOrder;
}
