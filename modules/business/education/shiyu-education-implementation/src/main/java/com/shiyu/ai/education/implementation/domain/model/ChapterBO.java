package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 教材章节节点，靠 parentId 串成章节树：根章节 parentId 为 0，chapterOrder 为同级排序。
 */
@Data
public class ChapterBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 所属教材。 */
    private Long textbookId;

    /** 父章节，根章节为 0。 */
    private Long parentId;

    /** 章节名称。 */
    private String name;

    /** 同级章节的展示顺序，升序排列。 */
    private Integer chapterOrder;

    /** 状态：1 正常，0 停用。 */
    private Integer status;
}
