package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.AchievementBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.time.LocalDateTime;

/**
 * {@code edu_achievement} 行：学生已获得的一项成就。
 * code 为成就编码，name/description/icon 为展示信息，earnedAt 为获得时间；
 * 按 studentId 归属学生，租户隔离继承自 TenantEntity。
 */
@Data
@Table("edu_achievement")
@EqualsAndHashCode(callSuper = true)
@AutoMapper(target = AchievementBO.class, reverseConvertGenerate = true)
public class AchievementDO extends TenantEntity {
    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 主键（自增），一条成就获得记录的标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 获得成就的学生标识，关联 edu_student。
     */
    private Long studentId;
    /**
     * 成就编码，同一成就的稳定标识，同一成就在不同学生的记录中取值相同。
     */
    private String code;
    /**
     * 成就名称，展示用。
     */
    private String name;
    /**
     * 成就说明，通常写明达成条件。
     */
    private String description;
    /**
     * 成就展示图标。
     */
    private String icon;
    /**
     * 成就获得时间。
     */
    private LocalDateTime earnedAt;
}
