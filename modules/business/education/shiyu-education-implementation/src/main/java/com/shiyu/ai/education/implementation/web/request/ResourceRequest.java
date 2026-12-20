package com.shiyu.ai.education.implementation.web.request;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/** 新建/修改学习资源条目的请求体：名称、类型、学科年级、难度、封面与资源链接。 */
@Data
public class ResourceRequest implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 资源 ID；新建时不传，修改时以路径 ID 为准。 */
    private Long id;

    /** 资源名称，必填。 */
    @NotBlank(message = "资源名称不能为空")
    private String name;

    /** 资源类型编码，必填，与按类型筛选的口径一致。 */
    @NotBlank(message = "资源类型不能为空")
    private String type;

    /** 学科编码，如 {@code MATH}，可空。 */
    private String subjectCode;
    /** 适用年级数值，可空。 */
    private Integer grade;
    /** 难度数值，可空。 */
    private Integer difficulty;
    /** 封面图地址，可空。 */
    private String coverUrl;

    /** 资源链接（文件或外链地址），必填。 */
    @NotBlank(message = "资源链接不能为空")
    private String url;

    /** 资源简介，可空。 */
    private String description;
    /** 状态编码；新建为空默认 1，修改为空保持原值。 */
    private Integer status;
}
