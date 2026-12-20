package com.shiyu.ai.iam.implementation.request;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 管理员重置用户密码的请求：指定新密码，或留空由服务端生成随机密码。
 */
@Data
@Schema(description = "重置密码请求")
public class ResetPasswordRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 新密码明文；为空时由服务端生成随机密码。
     */
    @Schema(description = "新密码（为空则自动生成随机密码）")
    private String password;
}
