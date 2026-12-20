package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.StudyRecordBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * {@code edu_study_record} 行：学生的一次学习/作答记录。
 * recordType 区分记录类型，练习记录以 submissionKey 做提交幂等、
 * 以 analysisApplied 标记能力分析是否已应用；selectedAnswer/correctAnswer/answerAnalysis
 * 保存作答与解析快照，score/accuracy/durationSec 为得分、正确率与耗时。
 */
@Data
@Table("edu_study_record")
@EqualsAndHashCode(callSuper = true)
@AutoMapper(target = StudyRecordBO.class, reverseConvertGenerate = true)
public class StudyRecordDO extends TenantEntity {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 主键（自增），一条学习/作答记录的标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 记录所属学生标识，关联 edu_student。
     */
    private Long studentId;
    /**
     * 本次学习/作答对应的知识点标识。
     */
    private Long knowledgeId;
    /**
     * 记录类型编码：LEARN 学习、PRACTICE 练习、REVIEW 复习、EXAM 考试（见 RecordType）。
     */
    private String recordType;
    /**
     * 本次作答的题目标识，关联 edu_question；非答题类记录（如纯学习）可为空。
     */
    private Long questionId;
    /** 幂等键：练习提交键，或开课标记的 {@code course-start:<courseId>}。 */
    private String submissionKey;
    /** 已提交答案的快照。 */
    private String selectedAnswer;
    /** 正确答案快照。 */
    private String correctAnswer;
    /** 解析快照。 */
    private String answerAnalysis;
    /** 已评分题目的能力维度。 */
    private String abilityDimension;
    /** 防止重复分析的标记。 */
    private Boolean analysisApplied;
    /**
     * 本次得分；练习记录答对为 100、答错为 0。
     */
    private Double score;
    /**
     * 正确率，0-1 小数（单题答对为 1、答错为 0）。
     */
    private Double accuracy;
    /**
     * 本次学习/作答耗时（秒）。
     */
    private Integer durationSec;
}
