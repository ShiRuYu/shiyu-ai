package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 学生在单个知识点上的六维能力画像（记忆/理解/应用/分析/评价/创造），
 * 各维与总体掌握度均为 0-100 分，总体掌握度低于 60 视为薄弱点。一条记录对应一个学生加一个知识点。
 */
@Data
public class AbilityBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 学生。 */
    private Long studentId;

    /** 知识点。 */
    private Long knowledgeId;

    /** 记忆维度得分，0-100。 */
    private Double remember;

    /** 理解维度得分，0-100。 */
    private Double understand;

    /** 应用维度得分，0-100。 */
    private Double apply;

    /** 分析维度得分，0-100。 */
    private Double analyze;

    /** 评价维度得分，0-100。 */
    private Double evaluate;

    /** 创造维度得分，0-100。 */
    private Double createScore;

    /** 六维汇总的总体掌握度，0-100；薄弱判定与出题难度选择以此为准。 */
    private Double overallMastery;

    /** 最近一次能力分更新时间。 */
    private LocalDateTime lastUpdate;

    /** 记录创建时间。 */
    private LocalDateTime createTime;

    /** 状态：1 正常，0 停用。 */
    private Integer status;
}
