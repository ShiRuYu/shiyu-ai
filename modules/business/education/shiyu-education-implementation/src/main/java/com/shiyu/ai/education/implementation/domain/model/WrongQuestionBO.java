package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 错题本条目：学生答错某题后入册，correctTimes 记录之后连续答对的次数（上限 2，
 * 非累计次数）；连续答对 2 次 status 置 0 视为已攻克（移出错题本待攻克列表），
 * 再答错则次数清零、status 恢复 1。BO/DO/请求与仓储注释均按此连续口径。
 */
@Data
public class WrongQuestionBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 连续答对达到此次数即视为已攻克，correctTimes 亦以此为上限。 */
    public static final int MASTERED_CORRECT_TIMES = 2;

    /** 状态：待攻克，仍在错题本待攻克列表中。 */
    public static final int STATUS_PENDING = 1;

    /** 状态：已攻克（连续答对 {@link #MASTERED_CORRECT_TIMES} 次）。 */
    public static final int STATUS_MASTERED = 0;

    /** 主键。 */
    private Long id;

    /** 学生。 */
    private Long studentId;

    /** 答错的题目。 */
    private Long questionId;

    /** 题目主要知识点，可为空。 */
    private Long knowledgeId;

    /** 最近一次作答的答案。 */
    private String studentAnswer;

    /** 连续答对次数，上限 2。 */
    private Integer correctTimes;

    /** 首次入册时间。 */
    private LocalDateTime createdAt;

    /** 最近更新时间。 */
    private LocalDateTime updatedAt;

    /** 状态：1 待攻克，0 已攻克（连续答对 2 次）。 */
    private Integer status;
}
