package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.AbilityBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.time.LocalDateTime;

/**
 * {@code edu_ability} 行：某学生在某知识点上的能力画像。
 * 以 studentId + knowledgeId 定位一条记录，remember/understand/apply/analyze/evaluate/createScore
 * 为布鲁姆六维得分，overallMastery 为综合掌握度，lastUpdate 为最近一次能力更新时间；
 * 租户与状态/删除标记继承自 TenantEntity。
 */
@Data
@Table("edu_ability")
@EqualsAndHashCode(callSuper = true)
@AutoMapper(target = AbilityBO.class, reverseConvertGenerate = true)
public class AbilityDO extends TenantEntity {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 主键（自增），一条能力画像记录的标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 画像所属学生标识，关联 edu_student，与 knowledgeId 共同定位一条能力画像。
     */
    private Long studentId;
    /**
     * 知识点标识，与 studentId 共同定位一条能力画像。
     */
    private Long knowledgeId;
    /**
     * 布鲁姆「记忆」维度得分，0-100。
     */
    private Double remember;
    /**
     * 布鲁姆「理解」维度得分，0-100。
     */
    private Double understand;
    /**
     * 布鲁姆「应用」维度得分，0-100。
     */
    private Double apply;
    /**
     * 布鲁姆「分析」维度得分，0-100。
     */
    private Double analyze;
    /**
     * 布鲁姆「评价」维度得分，0-100。
     */
    private Double evaluate;
    /**
     * 布鲁姆「创造」维度得分，0-100。
     */
    private Double createScore;
    /**
     * 综合掌握度，六维得分按布鲁姆权重加权，0-100。
     */
    private Double overallMastery;
    /**
     * 能力画像最近一次更新时间。
     */
    private LocalDateTime lastUpdate;
}
