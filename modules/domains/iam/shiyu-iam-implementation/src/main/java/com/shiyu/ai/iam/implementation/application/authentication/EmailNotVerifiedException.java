package com.shiyu.ai.iam.implementation.application.authentication;

import com.shiyu.ai.common.foundation.exception.BaseBizException;

/**
 * 邮箱未验证时拒绝登录的异常。只在账号的 email_verified 明确为 FALSE 时抛出；
 * NULL 是老账号 grandfather（放行），TRUE 是已验证（放行），所以这里不承载“未知”状态。
 *
 * <p>这是账号状态不允许登录的业务拒绝，不是入参错误。调用方（登录接口）会单独
 * 捕获并返回明确提示，而不是把它吞成通用登录失败。整型码取 409 保持逃逸映射
 * 不变：收敛前它继承 IllegalStateException，未被捕获时全局处理器映射 409。
 */
public class EmailNotVerifiedException extends BaseBizException {

    private static final long serialVersionUID = 1L;

    public EmailNotVerifiedException() {
        super("邮箱未验证，请先完成邮箱验证", 409);
    }
}
