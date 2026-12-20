package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.StudyPlanBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

/**
 * {@code edu_study_plan} 行：学生的一份学习计划。
 * studentId 为计划归属，targetKnowledgeId 为目标知识点，
 * startDate/endDate 为计划周期；计划明细见 StudyPlanItemDO，状态走继承的 status。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("edu_study_plan")
@AutoMapper(target = StudyPlanBO.class, reverseConvertGenerate = true)
@SuppressWarnings("serial")
public class StudyPlanDO extends TenantEntity {

    /**
     * 主键（自增），学习计划标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 计划所属学生标识，关联 edu_student。
     */
    private Long studentId;
    /**
     * 计划目标知识点标识。
     */
    private Long targetKnowledgeId;
    /**
     * 学习计划名称。
     */
    private String name;
    /**
     * 计划开始日期。
     */
    private LocalDate startDate;
    /**
     * 计划结束日期。
     */
    private LocalDate endDate;
}
