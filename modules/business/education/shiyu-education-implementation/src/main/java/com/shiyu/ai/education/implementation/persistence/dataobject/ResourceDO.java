package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.ResourceBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * {@code edu_resource} 行：一份学习资源（视频、文档等）。
 * type 区分资源类型，url 为访问地址，sizeBytes/durationSec 为大小与时长，
 * subjectCode/grade/difficulty 为适用范围，viewCount 为累计浏览量。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("edu_resource")
@AutoMapper(target = ResourceBO.class, reverseConvertGenerate = true)
@SuppressWarnings("serial")
public class ResourceDO extends TenantEntity {

    /**
     * 主键（自增），资源标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 资源名称。
     */
    private String name;
    /**
     * 资源类型编码：VIDEO/PDF/PPT/IMAGE/AUDIO/ANIMATION/QUIZ/EXPERIMENT/GAME。
     */
    private String type;
    /**
     * 资源访问地址。
     */
    private String url;
    /**
     * 资源文件大小（字节）。
     */
    private Long sizeBytes;
    /**
     * 资源时长（秒），音视频类资源填写。
     */
    private Integer durationSec;
    /**
     * 资源所属学科编码，对应 edu_subject.code，可为空。
     */
    private String subjectCode;
    /**
     * 资源适用年级（数值）。
     */
    private Integer grade;
    /**
     * 资源难度档位，数值越大越难。
     */
    private Integer difficulty;
    /**
     * 资源封面图地址。
     */
    private String coverUrl;
    /**
     * 资源简介。
     */
    private String description;
    /**
     * 资源累计浏览量。
     */
    private Long viewCount;
    /**
     * 资源记录的创建时间。
     */
    private LocalDateTime createdAt;
}
