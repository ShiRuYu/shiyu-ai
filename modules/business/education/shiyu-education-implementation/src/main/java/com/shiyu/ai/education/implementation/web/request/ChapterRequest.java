package com.shiyu.ai.education.implementation.web.request;

import com.fasterxml.jackson.annotation.JsonAlias;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/** 新建/修改教材章节的请求体：所属教材、名称、父章节、排序与状态。 */
@Data
public class ChapterRequest implements Serializable {

    /** 章节 ID；新建时不传，修改时以路径 ID 为准。 */
    private Long id;

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 所属教材 ID，必填。 */
    @NotNull(message = "教材ID不能为空")
    private Long textbookId;

    /** 章节名称，必填。 */
    @NotBlank(message = "章节名称不能为空")
    private String name;

    /** 父章节 ID；为空或 0 表示根章节。 */
    private Long parentId;

    /** 同级排序号，越小越靠前；为空默认 0，兼容入参别名 {@code sort}。 */
    @JsonAlias("sort")
    private Integer chapterOrder;

    /** 状态编码；为空默认 1。 */
    private Integer status;
}
