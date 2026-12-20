package com.shiyu.ai.education.implementation.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/** 新建/修改教材的请求体：名称、学科年级、出版社与 ISBN。 */
@Data
public class TextbookRequest implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 教材 ID；新建时不传，修改时以路径 ID 为准。 */
    private Long id;

    /** 教材名称，必填。 */
    @NotBlank(message = "教材名称不能为空")
    private String name;

    /** 学科编码，必填，如 {@code MATH}。 */
    @NotBlank(message = "科目编码不能为空")
    private String subjectCode;

    /** 适用年级数值，必填。 */
    @NotNull(message = "年级不能为空")
    private Integer grade;

    /** 出版社，必填。 */
    @NotBlank(message = "出版社不能为空")
    private String publisher;

    /** ISBN，可空。 */
    private String isbn;
    /** 状态编码；新建为空默认 1，修改为空保持原值。 */
    private Integer status;
}
