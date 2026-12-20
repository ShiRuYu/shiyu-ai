package com.shiyu.ai.iam.implementation.application.recovery;

import com.shiyu.ai.common.foundation.utils.PasswordUtils;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.port.repository.UserRepository;
import com.shiyu.ai.iam.implementation.service.VerificationCodeChannel;
import com.shiyu.ai.iam.implementation.service.VerificationCodeService;
import com.shiyu.ai.iam.implementation.utils.PasswordStrengthValidator;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;

import lombok.extern.slf4j.Slf4j;

/**
 * 找回密码用例：凭发到注册邮箱的验证码证明邮箱所有权后重置密码。
 * 先校验新密码强度再验验证码，弱密码不消耗一次性验证码；重置成功
 * 后把邮箱标记为已验证，并踢出该用户全部会话、清理 session 上下文。
 * 图形验证码只在签发邮箱验证码时校验，本流程不重复校验。
 */
@Slf4j
public final class AuthRecoveryUseCase {
    /**
     * 用户仓储，表示当前对象中的对应属性。
     */
    private final UserRepository userRepository;
    /**
     * 邮箱验证码服务：找回密码必须凭发到注册邮箱的验证码才能继续。图形验证码
     * 只在签发验证码时做人机校验（见 AuthServiceImpl.sendVerificationCode），
     * 不能证明操作者拥有这个邮箱，所以这里只认邮箱验证码。
     */
    private final VerificationCodeService verificationCodeService;
    /** 重置密码后踢出全部会话的会话入口。 */
    private final SaTokenHelper saTokenHelper;

    /**
     * 组装找回密码用例的协作依赖。
     *
     * @param userRepository 用户账号仓储。
     * @param verificationCodeService 邮箱验证码服务。
     * @param saTokenHelper 重置密码后踢出全部会话的会话入口。
     */
    public AuthRecoveryUseCase(
            UserRepository userRepository,
            VerificationCodeService verificationCodeService,
            SaTokenHelper saTokenHelper) {
        this.userRepository = userRepository;
        this.verificationCodeService = verificationCodeService;
        this.saTokenHelper = saTokenHelper;
    }

    /**
     * 找回密码：凭发到注册邮箱的 6 位验证码证明邮箱所有权，通过才能改密码。
     * 图形验证码只在签发邮箱验证码时校验，不在这里重复校验（code 参数本身
     * 就是邮箱验证码，不是图形验证码）。
     *
     * @param email 注册邮箱，验证码发往该地址并据此查找账号
     * @param newPassword 明文新密码，须先通过强度校验，编码后入库
     * @param code 发到该邮箱的 6 位验证码。
     * @param captchaKey 保留参数（兼容旧调用），本次流程不再使用。
     * @return 密码更新成功返回 {@code true}；验证码错误或邮箱未注册时抛异常
     */
    public boolean forgetPassword(
            String email, String newPassword, String code, String captchaKey) {
        log.info("忘记密码: emailPresent={}", email != null);
        // 先校验新密码强度：弱密码直接拒绝，不消耗一次性的邮箱验证码。
        PasswordStrengthValidator.validate(newPassword);
        if (!verificationCodeService.verifyCode(VerificationCodeChannel.EMAIL, email, code)) {
            throw new IllegalArgumentException("邮箱验证码错误或已过期");
        }
        UserBO user = userRepository.selectByEmail(email);
        if (user == null) {
            // 不把邮箱地址写进异常信息，避免用报错反推某个邮箱是否注册过。
            throw new IllegalArgumentException("该邮箱未注册或验证码无效");
        }
        user.setPassword(PasswordUtils.encode(newPassword));
        // 找回密码已凭发到该邮箱的 6 位验证码证明邮箱所有权，成功后即已验证。
        // 不置 TRUE 的话，FALSE 的账号即使证明了邮箱也永远登不进，是死锁。
        user.setEmailVerified(Boolean.TRUE);
        boolean updated = userRepository.update(user);
        if (updated) {
            saTokenHelper.logout(user.getId());
            saTokenHelper.clearUserContextSession();
        }
        log.info("密码重置成功: userIdPresent={}", user.getId() != null);
        return updated;
    }
}
