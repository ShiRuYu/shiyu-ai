package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 学习资源（视频、文档、动画等）的元数据，文件本体在 url 指向的存储中。
 * 列表与分页查询只返回启用（status=1）的资源。
 */
@Data
public class ResourceBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 资源名称。 */
    private String name;

    /** 资源类型：VIDEO/PDF/PPT/IMAGE/AUDIO/ANIMATION/QUIZ/EXPERIMENT/GAME。 */
    private String type;

    /** 资源访问地址。 */
    private String url;

    /** 文件大小，单位字节。 */
    private Long sizeBytes;

    /** 音视频时长，单位秒；非音视频资源可为空。 */
    private Integer durationSec;

    /** 所属学科编码，可为空。 */
    private String subjectCode;

    /** 适用年级，可为空。 */
    private Integer grade;

    /** 难度档位 1-4，可为空。 */
    private Integer difficulty;

    /** 封面图地址。 */
    private String coverUrl;

    /** 资源简介。 */
    private String description;

    /** 累计浏览次数。 */
    private Long viewCount;

    /** 创建时间。 */
    private LocalDateTime createdAt;

    /** 状态：0 禁用，1 启用。 */
    private Integer status;
}
