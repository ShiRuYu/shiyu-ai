package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.SubjectBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * {@code edu_subject} 行：学科字典项。
 * code 为学科编码（课程、考试、题目等以 subjectCode 引用），
 * gradeLevel 为适用学段，icon 为展示图标，sortOrder 为字典排序号。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("edu_subject")
@AutoMapper(target = SubjectBO.class, reverseConvertGenerate = true)
@SuppressWarnings("serial")
public class SubjectDO extends TenantEntity {

    /**
     * 主键（自增），学科字典项标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 学科编码，跨表引用键：课程、考试、题目、教材、资源以 subjectCode 引用本列。
     */
    private String code;
    /**
     * 学科名称。
     */
    private String name;
    /**
     * 适用学段编码（K0/K1/K2/K3，ALL 表示全学段）。
     */
    private String gradeLevel;
    /**
     * 学科展示图标。
     */
    private String icon;
    /**
     * 学科字典排序号。
     */
    private Integer sortOrder;
}
