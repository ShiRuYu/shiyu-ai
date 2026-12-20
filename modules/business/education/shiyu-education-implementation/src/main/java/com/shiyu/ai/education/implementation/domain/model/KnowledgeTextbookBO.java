package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 知识点在教材中的定位关联：某知识点出现在某教材的某章节，
 * 供按章节取知识点、按知识点反查教材出处。
 */
@Data
public class KnowledgeTextbookBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 知识点。 */
    private Long knowledgeId;

    /** 教材。 */
    private Long textbookId;

    /** 所在教材章节，可为空。 */
    private Long chapterId;

    /** 状态：1 正常，0 停用。 */
    private Integer status;
}
