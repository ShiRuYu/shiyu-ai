package com.shiyu.ai.iam.implementation.service;

/**
 * 邮箱 / 短信验证码服务。
 *
 * <p>找回密码与验证码登录必须凭本服务签发的验证码才能继续：图形验证码只能证明
 * “操作者是真人”，不能证明“操作者拥有这个邮箱或手机号”，两者缺一不可。
 *
 * <p>验证码一次有效，10 分钟过期，同一收件人最多试 5 次，超限即作废。
 */
public interface VerificationCodeService {

    /**
     * 签发并投递验证码。
     *
     * <p>不校验收件人是否已注册：对未注册的收件人也会走一次投递流程（实际是否
     * 投递由投递器决定），避免用“发没发码”反推注册状态。没有配置
     * {@link VerificationCodeSender} 时直接抛错，绝不静默放行。
     *
     * @param channel 投递渠道（邮箱 / 短信）。
     * @param recipient 收件人（邮箱地址或手机号）。
     * @throws IllegalStateException 未配置验证码投递器时抛出。
     */
    void sendCode(VerificationCodeChannel channel, String recipient);

    /**
     * 校验验证码。校验成功即消费掉该验证码，同一个码不能用两次。
     *
     * @param channel 投递渠道（邮箱 / 短信）。
     * @param recipient 收件人（邮箱地址或手机号）。
     * @param code 用户提交的验证码。
     * @return 验证码正确且未过期、未超限时返回 true，否则返回 false。
     */
    boolean verifyCode(VerificationCodeChannel channel, String recipient, String code);

    /**
     * 判断指定渠道是否接通了投递器。注册等流程在校验验证码之前先查
     * 这里：没接通时直接报“通道未配置”，而不是拿“验证码错误”搪塞，
     * 更不能静默放行。
     *
     * @param channel 投递渠道（邮箱 / 短信）。
     * @return 已配置投递器时返回 true，否则返回 false。
     */
    boolean isChannelConfigured(VerificationCodeChannel channel);
}
