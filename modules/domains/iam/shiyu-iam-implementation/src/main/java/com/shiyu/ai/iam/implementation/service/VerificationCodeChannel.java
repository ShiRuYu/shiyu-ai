package com.shiyu.ai.iam.implementation.service;

/**
 * 验证码投递渠道。
 *
 * <p>邮箱验证码用于找回密码，短信验证码用于验证码登录。图形验证码不属于此类，
 * 图形验证码只做人机校验，不能证明邮箱或手机号的所有权。
 */
public enum VerificationCodeChannel {
    /** 邮箱验证码。 */
    EMAIL,
    /** 短信验证码。 */
    SMS
}
