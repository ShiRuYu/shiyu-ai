package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 学生已获得的成就记录（成长档案）：一条表示某学生解锁了某项成就，earnedAt 为解锁时刻。
 */
@Data
public class AchievementBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 获得成就的学生。 */
    private Long studentId;

    /** 成就编码，同一成就的稳定标识。 */
    private String code;

    /** 成就名称，展示用。 */
    private String name;

    /** 成就说明，通常写明达成条件。 */
    private String description;

    /** 成就图标地址或标识。 */
    private String icon;

    /** 获得（解锁）时间。 */
    private LocalDateTime earnedAt;

    /** 状态：1 正常，0 停用。 */
    private Integer status;
}
