package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 教材版本：同一学科、年级可有多个版本，以 publisher 区分（如人教版、北师大版），章节树见 ChapterBO。
 */
@Data
public class TextbookBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 教材名称。 */
    private String name;

    /** 学科编码，对应 SubjectBO.code。 */
    private String subjectCode;

    /** 适用年级。 */
    private Integer grade;

    /** 出版社或版本，如人教版。 */
    private String publisher;

    /** ISBN，可为空。 */
    private String isbn;

    /** 创建时间。 */
    private LocalDateTime createTime;

    /** 状态：1 正常，0 停用。 */
    private Integer status;
}
