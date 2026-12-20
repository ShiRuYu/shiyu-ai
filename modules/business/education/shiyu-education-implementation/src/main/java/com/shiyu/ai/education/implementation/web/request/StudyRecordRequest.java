package com.shiyu.ai.education.implementation.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/** 新增学习记录的请求体：学生、知识点、记录类型，及可选题目、分数、正确率与用时。 */
@Data
public class StudyRecordRequest implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 学习记录 ID；新增时不传，由服务端生成。 */
    private Long id;

    /** 学生 ID，必填，取自请求体而非登录用户。 */
    @NotNull(message = "学生ID不能为空")
    private Long studentId;

    /** 知识点 ID，必填。 */
    @NotNull(message = "知识点ID不能为空")
    private Long knowledgeId;

    /** 记录类型，必填：LEARN 学习、PRACTICE 练习、REVIEW 复习、EXAM 考试。 */
    @NotBlank(message = "学习记录类型不能为空")
    private String recordType;

    /** 关联题目 ID，练习/考试类记录使用，可空。 */
    private Long questionId;
    /** 本次得分，可空。 */
    private Double score;
    /** 正确率（0~1 小数），可空；总览平均正确率按此换算为百分比。 */
    private Double accuracy;
    /** 用时（秒），可空；总览学习时长按此累计。 */
    private Integer durationSec;
}
