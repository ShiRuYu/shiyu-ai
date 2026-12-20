package com.shiyu.ai.iam.implementation.request;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 账号密码登录/注册共用请求：登录校验用户名、密码与图形验证码；注册时另需邮箱及邮箱验证码。
 * <p>{@code roleId} 可指定登录后默认生效角色，未传则按既有登录上下文或默认角色处理。
 */
@Data
@Schema(description = "登录/注册请求")
public class LoginRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 登录用户名；注册时为新建账号名。
     */
    @NotBlank(message = "用户名不能为空")
    @Schema(description = "用户名")
    private String username;

    /**
     * 登录密码明文；注册时为初始密码，服务端加密后存储。
     */
    @NotBlank(message = "密码不能为空")
    @Schema(description = "密码")
    private String password;

    /**
     * 用户输入的图形验证码，登录校验防刷。
     */
    @Schema(description = "验证码")
    private String captcha;

    /**
     * 图形验证码 key，从 /captcha 接口获取，与 {@code captcha} 配对校验。
     */
    @Schema(description = "验证码Key（从 /captcha 接口获取）")
    private String captchaKey;

    /**
     * 邮箱验证码，注册时必填，用于证明邮箱归属。
     */
    @Schema(description = "邮箱验证码（注册时必填）")
    private String emailCode;

    /**
     * 登录后默认生效角色 ID，可选；须为用户已获授角色。
     */
    @Schema(description = "登录后默认角色ID（可选）")
    private Long roleId;

    /**
     * 邮箱，注册时必填并须通过邮箱验证码校验。
     */
    @Schema(description = "邮箱（注册时必填）")
    private String email;

    /**
     * 手机号，可选绑定信息。
     */
    @Schema(description = "手机号")
    private String phone;
}
