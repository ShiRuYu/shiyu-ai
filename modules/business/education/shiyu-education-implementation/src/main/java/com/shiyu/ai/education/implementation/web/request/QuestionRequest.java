package com.shiyu.ai.education.implementation.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/** 新建/修改题目的请求体：题干、题型与用途、学科年级、难度、选项、答案解析与标签。 */
@Data
public class QuestionRequest implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 题目 ID；新建时不传，修改时以路径 ID 为准。 */
    private Long id;

    /** 题目标题/题干，必填。 */
    @NotBlank(message = "题目标题不能为空")
    private String title;

    /** 题型编码，必填：CHOICE 选择、FILL 填空、SOLVE 解答、JUDGE 判断、ESSAY 论述、EXPERIMENT 实验。 */
    @NotBlank(message = "题目类型不能为空")
    private String type;

    /** 题目用途为 PRACTICE 或 EXAM_PRIVATE；未填写时创建公开练习题。 */
    @Pattern(regexp = "PRACTICE|EXAM_PRIVATE", message = "题目用途无效")
    @Schema(allowableValues = {"PRACTICE", "EXAM_PRIVATE"})
    private String purpose;

    /** 题目业务编码，可空。 */
    private String code;

    /** 学科编码，必填，如 {@code MATH}。 */
    @NotBlank(message = "科目编码不能为空")
    private String subjectCode;

    /** 适用年级数值，必填。 */
    @NotNull(message = "年级不能为空")
    private Integer grade;

    /** 难度数值，必填，与按难度筛选的口径一致。 */
    @NotNull(message = "难度不能为空")
    private Integer difficulty;

    /** 能力维度标识，如记忆/理解/应用等维度编码，可空。 */
    private String abilityDimension;
    /** 选项内容（选择题等有选项题型使用），格式由前端约定。 */
    private String options;

    /** 标准答案，必填。 */
    @NotBlank(message = "答案不能为空")
    private String answer;

    /** 答案解析，可空。 */
    private String analysis;
    /** 标签，多个标签的分隔格式由前端约定。 */
    private String tags;
    /** 状态编码；新建为空默认 1，修改为空保持原值。 */
    private Integer status;
}
