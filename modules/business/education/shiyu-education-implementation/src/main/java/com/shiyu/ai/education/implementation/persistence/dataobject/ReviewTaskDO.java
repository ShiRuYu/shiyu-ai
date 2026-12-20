package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.ReviewTaskBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * {@code edu_review_task} 行：为学生排定的一次知识点复习任务。
 * studentId + knowledgeId 定位复习对象，questionId 为本次复习所用题目（可空），
 * reviewDate/reviewRound 为计划日期与轮次，resultScore/completedAt 记录完成结果；
 * 任务状态走继承的 status。租户 + studentId + knowledgeId + reviewDate 同日唯一，
 * 由唯一索引 uk_rt_tenant_student_knowledge_date 约束未删行，仓储新增时先判重幂等返回。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("edu_review_task")
@AutoMapper(target = ReviewTaskBO.class, reverseConvertGenerate = true)
@SuppressWarnings("serial")
public class ReviewTaskDO extends TenantEntity {

    /**
     * 主键（自增），复习任务标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 复习任务所属学生标识，关联 edu_student。
     */
    private Long studentId;
    /**
     * 待复习知识点标识。
     */
    private Long knowledgeId;

    /**
     * 本次复习所用题目标识（关联 edu_question），可为空；非持久化字段（@Column(ignore = true)），不落 edu_review_task 表。
     */
    @Column(ignore = true)
    private Long questionId;

    /**
     * 计划复习日期。
     */
    private LocalDate reviewDate;
    /**
     * 复习轮次（第几轮，取值 1-6）。
     */
    private Integer reviewRound;
    /**
     * 本次复习得分，未完成时为空。
     */
    private Double resultScore;
    /**
     * 任务完成时间，未完成时为空。
     */
    private LocalDateTime completedAt;
}
