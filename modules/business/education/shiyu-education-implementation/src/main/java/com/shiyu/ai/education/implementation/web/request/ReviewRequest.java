package com.shiyu.ai.education.implementation.web.request;

import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 新建/修改复习任务的请求体：学生、知识点、复习日期与轮次、状态、结果分数与完成时间。 */
@Data
public class ReviewRequest implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 复习任务 ID；新建时不传，修改时以路径 ID 为准。 */
    private Long id;

    /** 学生 ID，必填，取自请求体而非登录用户。 */
    @NotNull(message = "学生ID不能为空")
    private Long studentId;

    /** 要复习的知识点 ID，必填。 */
    @NotNull(message = "知识点ID不能为空")
    private Long knowledgeId;

    /** 状态编码：0 待复习、1 复习中、2 已完成、3 未通过、4 已过期；新建为空默认 0。 */
    private Integer status;
    /** 计划复习日期；新建为空默认今天。 */
    private LocalDate reviewDate;
    /** 复习轮次（第几轮）；新建为空默认 1。 */
    private Integer reviewRound;
    /** 本次复习结果分数，可空。 */
    private Double resultScore;
    /** 完成时间，可空；新建时原样写入，修改时非空才覆盖（为空保持原值），完成登记接口写入当前时间。 */
    private LocalDateTime completedAt;
}
