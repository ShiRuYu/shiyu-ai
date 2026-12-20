package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.QuestionBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * {@code edu_question} 行：题库中的一道题。
 * code 为题目编码，type/purpose/subjectCode/grade/difficulty/abilityDimension 为分类维度，
 * title/options/answer/analysis 为题干、选项、答案与解析，usedCount 为累计被使用次数。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("edu_question")
@AutoMapper(target = QuestionBO.class, reverseConvertGenerate = true)
@SuppressWarnings("serial")
public class QuestionDO extends TenantEntity {

    /**
     * 主键（自增），题目标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 题目业务编码，租户内标识一道题，可按此查题。
     */
    private String code;
    /**
     * 题型编码，取值见 QuestionType（CHOICE 选择题/FILL 填空题/SOLVE 解答题/JUDGE 判断题/ESSAY 论述题/EXPERIMENT 实验题）。
     */
    private String type;
    /** 此题目的答案对学生的可见性策略。 */
    private String purpose;
    /**
     * 题目所属学科编码，对应 edu_subject.code。
     */
    private String subjectCode;
    /**
     * 题目适用年级（数值）。
     */
    private Integer grade;
    /**
     * 难度档位：1 基础、2 中等、3 困难、4 竞赛（见 DifficultyLevel）。
     */
    private Integer difficulty;
    /**
     * 考查的能力维度编码（remember/understand/apply/analyze/evaluate/create，对应布鲁姆六维）。
     */
    private String abilityDimension;
    /**
     * 题干内容。
     */
    private String title;
    /**
     * 选项，JSON 数组文本；非选择题可为空。
     */
    private String options;
    /**
     * 标准答案。
     */
    private String answer;
    /**
     * 答案解析。
     */
    private String analysis;
    /**
     * 题目来源，如真题出处。
     */
    private String source;
    /**
     * 题目标签，JSON 数组字符串。
     */
    private String tags;
    /**
     * 累计被使用次数，每次使用后加一。
     */
    private Long usedCount;
}
