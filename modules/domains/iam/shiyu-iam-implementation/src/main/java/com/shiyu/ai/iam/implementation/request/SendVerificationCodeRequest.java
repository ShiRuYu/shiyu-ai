package com.shiyu.ai.iam.implementation.request;

import com.shiyu.ai.iam.implementation.service.VerificationCodeChannel;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 封装 Send Verification Code 操作所需的请求条件和输入数据。
 */
@Data
@Schema(description = "发送邮箱 / 短信验证码请求")
public class SendVerificationCodeRequest implements Serializable {

    /** serialVersionUID 属性，保存当前对象中的业务数据或协作依赖。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 验证码投递渠道：EMAIL（邮箱）或 SMS（短信）。 */
    @NotNull(message = "验证码渠道不能为空")
    @Schema(description = "验证码渠道：EMAIL 或 SMS")
    private VerificationCodeChannel channel;

    /** 收件人：邮箱地址或手机号。 */
    @NotBlank(message = "收件人不能为空")
    @Schema(description = "收件人（邮箱地址或手机号）")
    private String recipient;

    /** 图形验证码 key（从 /captcha 接口获取）。 */
    @NotBlank(message = "验证码Key不能为空")
    @Schema(description = "图形验证码Key（从 /captcha 接口获取）")
    private String captchaKey;

    /** 用户输入的图形验证码。 */
    @NotBlank(message = "图形验证码不能为空")
    @Schema(description = "用户输入的图形验证码")
    private String captchaCode;
}
