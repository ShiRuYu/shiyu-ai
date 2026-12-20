package com.shiyu.ai.education.implementation.domain.model;

import com.shiyu.ai.education.implementation.domain.RecordType;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 一次学习或答题记录，recordType 区分学习、练习、复习、考试。练习提交带 submissionKey
 * 与答案快照以支持幂等重试；analysisApplied 保证同一记录只更新一次能力画像。
 */
@Data
public class StudyRecordBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 学生。 */
    private Long studentId;

    /** 所涉知识点，非知识点类记录可为空。 */
    private Long knowledgeId;

    /** 记录类型：LEARN/PRACTICE/REVIEW/EXAM，见 RecordType。 */
    private RecordType recordType;

    /** 所答题目，非答题类记录可为空。 */
    private Long questionId;

    /**
     * 幂等键：练习记录为客户端为正式提交的答案生成的键；开课标记（LEARN）为服务端
     * 生成的 {@code course-start:<courseId>}，标识已开始学习的课程。
     */
    private String submissionKey;

    /** 已提交答案的快照。 */
    private String selectedAnswer;

    /** 用于幂等重试的正确答案快照。 */
    private String correctAnswer;

    /** 用于幂等重试的解析快照。 */
    private String answerAnalysis;

    /** 批改答案时记录的题目能力维度。 */
    private String abilityDimension;

    /** 标记可信学习记录是否已计入能力画像。 */
    private Boolean analysisApplied;

    /** 本次得分；练习记录答对为 100、答错为 0。 */
    private Double score;

    /** 正确率，0-1 的小数；单题练习答对为 1、答错为 0。 */
    private Double accuracy;

    /** 用时，单位秒。 */
    private Integer durationSec;

    /** 记录产生时间。 */
    private LocalDateTime createTime;

    /** 状态：1 正常，0 停用。 */
    private Integer status;
}
