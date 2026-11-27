package com.shiyu.ai.iam.implementation.service;

/**
 * 验证码投递器（邮件 / 短信网关的抽象）。
 *
 * <p>仓库内目前没有提供任何实现：没有接入邮件服务，也没有接入短信网关。
 * {@link InMemoryVerificationCodeService} 在找不到投递器 Bean 时会直接拒绝发送
 * （fail-closed），找回密码与验证码登录在接通投递器之前不可用。
 *
 * <p>要启用验证码流程，实现本接口并注册为 Spring Bean 即可，例如用 SMTP 发邮件、
 * 用短信网关发短信。实现方不得在日志里输出验证码明文。
 */
public interface VerificationCodeSender {

    /**
     * 向指定收件人投递一次性验证码。
     *
     * @param channel 投递渠道（邮箱 / 短信）。
     * @param recipient 收件人（邮箱地址或手机号）。
     * @param code 6 位数字验证码明文，只在此次调用内有效。
     */
    void send(VerificationCodeChannel channel, String recipient, String code);
}
