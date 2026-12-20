package com.shiyu.ai.iam.implementation.vo;

import com.shiyu.ai.iam.implementation.domain.model.TenantBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 租户返回视图：含父子层级、联系信息、域名、状态与审计时间，{@code children} 构成租户树。
 */
@Data
@SuppressWarnings("serial")
@AutoMapper(target = TenantBO.class)
public class TenantVO implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 租户 ID。
     */
    private Long id;

    /** 父租户ID（null=根租户） */
    private Long parentId;

    /**
     * 租户编码，全局唯一。
     */
    private String code;

    /**
     * 租户名称。
     */
    private String name;

    /**
     * 租户联系人姓名。
     */
    private String contactName;

    /**
     * 租户联系电话。
     */
    private String contactPhone;

    /**
     * 租户地址。
     */
    private String address;

    /**
     * 租户绑定域名，可为空。
     */
    private String domain;

    /**
     * 租户简介。
     */
    private String intro;

    /** 排序 */
    private Integer order;

    /** 负责人 */
    private String leader;

    /** 联系电话 */
    private String phone;

    /** 邮箱 */
    private String email;

    /** 备注 */
    private String remark;

    /**
     * 启用状态：1 正常，0 停用。
     */
    private Integer status;

    /**
     * 创建时间。
     */
    private LocalDateTime createTime;

    /**
     * 最近更新时间。
     */
    private LocalDateTime updateTime;

    /** 子租户列表 */
    private List<TenantVO> children;
}
