package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.StudyPlanItemBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * {@code edu_study_plan_item} 行：学习计划中的一条日程明细。
 * planId 指向所属计划，knowledgeId 为当日要学的知识点，
 * planDate 为计划日期、orderNo 为当日排序，completedAt 非空表示已完成。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("edu_study_plan_item")
@AutoMapper(target = StudyPlanItemBO.class, reverseConvertGenerate = true)
@SuppressWarnings("serial")
public class StudyPlanItemDO extends TenantEntity {

    /**
     * 主键（自增），计划明细标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属学习计划标识，关联 edu_study_plan。
     */
    private Long planId;

    /**
     * 当日要学的知识点标识。
     */
    private Long knowledgeId;

    /**
     * 计划学习日期。
     */
    private LocalDate planDate;

    /**
     * 本条明细在计划日期当天的排序号，升序排列。
     */
    private Integer orderNo;

    /**
     * 明细完成时间，非空表示已完成。
     */
    private LocalDateTime completedAt;
}
