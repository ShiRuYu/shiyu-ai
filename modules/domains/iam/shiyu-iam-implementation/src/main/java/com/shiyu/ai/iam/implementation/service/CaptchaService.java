package com.shiyu.ai.iam.implementation.service;

import com.shiyu.ai.iam.implementation.vo.CaptchaVO;

/**
 * 图形验证码服务：生成、校验与销毁验证码，答案只存进程内存
 * （6 位字符、5 分钟过期、最多尝试 3 次、校验成功即销毁），多实例部署时不共享。
 */
public interface CaptchaService {

    /**
     * 生成验证码
     *
     * @return 验证码信息（CaptchaVO 对象）
     */
    CaptchaVO generateCaptcha();

    /**
     * 验证验证码
     *
     * @param key 验证码 key
     * @param code 用户输入的验证码
     * @return 验证结果
     */
    boolean validateCaptcha(String key, String code);

    /**
     * 销毁验证码（使用后立即销毁）
     *
     * @param key 验证码 key
     */
    void destroyCaptcha(String key);
}
