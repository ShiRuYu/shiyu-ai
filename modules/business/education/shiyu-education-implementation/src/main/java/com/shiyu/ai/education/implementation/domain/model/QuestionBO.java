package com.shiyu.ai.education.implementation.domain.model;

import com.shiyu.ai.education.implementation.domain.QuestionPurpose;
import com.shiyu.ai.education.implementation.domain.QuestionType;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 表示 题目 领域对象的业务状态和属性。
 */
@Data
public class QuestionBO implements Serializable {

    /**
     * serialVersionUID 属性，保存当前对象中的业务数据或协作依赖。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 标识，表示当前对象中的对应属性。
     */
    private Long id;

    /**
     * 编码，表示当前对象中的对应属性。
     */
    private String code;

    /** 题型，落库为 {@link QuestionType#getCode()}。 */
    private QuestionType type;

    /** 用途：PRACTICE 的答案可返回给学生，EXAM_PRIVATE 的答案须保密；落库为编码。 */
    private QuestionPurpose purpose;

    /**
     * 学科编码，表示当前对象中的对应属性。
     */
    private String subjectCode;

    /**
     * grade 属性，保存当前对象中的业务数据或协作依赖。
     */
    private Integer grade;

    /**
     * difficulty 属性，保存当前对象中的业务数据或协作依赖。
     */
    private Integer difficulty;

    /**
     * abilityDimension 属性，保存当前对象中的业务数据或协作依赖。
     */
    private String abilityDimension;

    /**
     * 标题，表示当前对象中的对应属性。
     */
    private String title;

    /**
     * 选项，表示当前对象中的对应属性。
     */
    private String options;

    /**
     * answer 属性，保存当前对象中的业务数据或协作依赖。
     */
    private String answer;

    /**
     * analysis 属性，保存当前对象中的业务数据或协作依赖。
     */
    private String analysis;

    /**
     * 来源，表示当前对象中的对应属性。
     */
    private String source;

    /**
     * tags 属性，保存当前对象中的业务数据或协作依赖。
     */
    private String tags;

    /**
     * usedCount 属性，保存当前对象中的业务数据或协作依赖。
     */
    private Long usedCount;

    /** 状态（依据业务灵活定义） */
    private Integer status;
}
