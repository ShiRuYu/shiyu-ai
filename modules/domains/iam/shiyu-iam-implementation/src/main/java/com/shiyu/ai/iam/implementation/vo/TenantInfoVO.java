package com.shiyu.ai.iam.implementation.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 租户简要信息：编码、名称与租户树展示路径，用于可用租户列表与切换入口。
 */
@Data
public class TenantInfoVO implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 租户 ID，切换租户时以此提交。
     */
    private Long id;
    /**
     * 租户编码。
     */
    private String code;
    /**
     * 租户名称。
     */
    private String name;

    /** 租户树展示路径，例如：A / A1 / A1-1。 */
    private String pathName;
}
