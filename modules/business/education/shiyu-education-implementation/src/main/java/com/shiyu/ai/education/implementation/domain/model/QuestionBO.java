package com.shiyu.ai.education.implementation.domain.model;

import com.shiyu.ai.education.implementation.domain.QuestionPurpose;
import com.shiyu.ai.education.implementation.domain.QuestionType;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 题库题目，题干、选项、答案、解析齐全。purpose 决定答案可见性：
 * 练习题的答案可下发给学生，考试私密题的答案必须保密；difficulty 1-4 对应 DifficultyLevel。
 */
@Data
public class QuestionBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 题目编号，租户内的业务编码，可按此查题。 */
    private String code;

    /** 题型，落库为 {@link QuestionType#getCode()}。 */
    private QuestionType type;

    /** 用途：PRACTICE 的答案可返回给学生，EXAM_PRIVATE 的答案须保密；落库为编码。 */
    private QuestionPurpose purpose;

    /** 学科编码，对应 SubjectBO.code。 */
    private String subjectCode;

    /** 适用年级。 */
    private Integer grade;

    /** 难度：1 基础，2 中等，3 困难，4 竞赛。 */
    private Integer difficulty;

    /** 考查的能力维度：remember/understand/apply/analyze/evaluate/create。 */
    private String abilityDimension;

    /** 题干内容。 */
    private String title;

    /** 选项，JSON 数组文本；非选择题可为空。 */
    private String options;

    /** 标准答案。 */
    private String answer;

    /** 答案解析。 */
    private String analysis;

    /** 题目来源，如真题出处。 */
    private String source;

    /** 标签，JSON 数组文本。 */
    private String tags;

    /** 累计被选用次数，组卷或练习抽题时递增。 */
    private Long usedCount;

    /** 状态：0 禁用，1 启用。 */
    private Integer status;
}
