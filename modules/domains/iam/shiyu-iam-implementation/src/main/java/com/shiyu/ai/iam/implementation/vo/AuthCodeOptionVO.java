package com.shiyu.ai.iam.implementation.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 权限码选项视图，供角色授权等下拉选择使用；除完整编码外，
 * 另拆出模块、资源、动作三段便于前端分组展示，段缺失时对应字段为空串。
 */
@Data
public class AuthCodeOptionVO implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 权限码 ID，授权时以此提交。
     */
    private Long id;

    /**
     * 权限码展示名称。
     */
    private String name;

    /**
     * 完整权限编码，如 {@code agent:document:read}。
     */
    private String code;

    /**
     * 编码首段：所属模块，无编码时为空串。
     */
    private String module;

    /**
     * 编码中间段拼接：资源路径，两段式编码时为空串。
     */
    private String resource;

    /**
     * 编码末段：动作（如 read/write），单段编码时为空串。
     */
    private String action;

    /**
     * 启用状态：1 启用，0 停用。
     */
    private Integer status;

    /**
     * 创建时间。
     */
    private LocalDateTime createTime;
}
