package com.shiyu.ai.iam.implementation.application.authentication;

/**
 * 邮箱未验证时拒绝登录的异常。只在账号的 email_verified 明确为 FALSE 时抛出；
 * NULL 是老账号 grandfather（放行），TRUE 是已验证（放行），所以这里不承载“未知”状态。
 *
 * <p>继承 IllegalStateException 而不是 IllegalArgumentException：这不是入参错误，是账号状态
 * 不允许登录。调用方（登录接口）会单独捕获并返回明确提示，而不是把它吞成通用登录失败。
 */
public class EmailNotVerifiedException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    public EmailNotVerifiedException() {
        super("邮箱未验证，请先完成邮箱验证");
    }
}
