package com.shiyu.ai.common.foundation.domain;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 实体公共字段基类：创建/更新审计信息、状态与逻辑删除标志。
 */
@Data
public class BaseEntity implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 创建者 */
    private String createBy;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新者 */
    private String updateBy;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 状态（依据业务灵活定义，参考对应业务枚举） */
    private Integer status;

    /** 删除标志（0：正常 1：已删除） */
    private Integer delFlag;
}
