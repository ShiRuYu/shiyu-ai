package com.shiyu.ai.education.implementation.web.request;

import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/** 登记/修改错题记录的请求体：学生、题目、知识点、学生作答与连续答对次数；状态由连续答对次数推导。 */
@Data
public class WrongQuestionRequest implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 错题记录 ID；新建时不传，修改时以路径 ID 为准。 */
    private Long id;

    /** 学生 ID，必填，取自请求体而非登录用户。 */
    @NotNull(message = "学生ID不能为空")
    private Long studentId;

    /** 答错的题目 ID，必填。 */
    @NotNull(message = "题目ID不能为空")
    private Long questionId;

    /** 题目所属知识点 ID，可空。 */
    private Long knowledgeId;
    /** 学生当时的作答内容，可空。 */
    private String studentAnswer;
    /** 此后连续答对该题的次数（上限 2，非累计，答错清零）；为空按 0，超出范围由服务层钳制到 0-2。 */
    private Integer correctTimes;
    /** 状态编码，兼容保留：服务层按连续答对次数推导（达到 2 为 0 已攻克，否则 1 待攻克），传入值不采纳。 */
    private Integer status;
}
