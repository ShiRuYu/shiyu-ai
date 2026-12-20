package com.shiyu.ai.iam.implementation.vo;

import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 图形验证码下发结果：前端展示图片并回传 {@code key} 与用户输入，服务端据此校验；有效期以秒计。
 */
@Data
@NoArgsConstructor
public class CaptchaVO {

    /** 验证码 key（用于后续验证） */
    private String key;

    /** 验证码图片（SVG 文本，前端直接渲染） */
    private String image;

    /** 有效期（秒），非过期时刻 */
    private Long expireTime;

    /**
     * 构造图形验证码结果。
     *
     * @param key 验证码 key，前端回传以配对校验用户输入
     * @param image SVG 验证码图片文本，前端直接渲染
     * @param expireTime 有效期（秒），超时后须重新获取
     */
    public CaptchaVO(String key, String image, Long expireTime) {
        this.key = key;
        this.image = image;
        this.expireTime = expireTime;
    }
}
