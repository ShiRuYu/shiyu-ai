package com.shiyu.ai.common.foundation.utils;

import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;

/**
 * 国际化消息解析工具：按当前 Locale 从 Spring MessageSource 取文案，
 * MessageSource 首次使用时从容器懒加载并缓存。
 */
public class MessageUtils {

    /** 懒加载并缓存的国际化消息源。 */
    private static volatile MessageSource MESSAGE_SOURCE;

    private static MessageSource getMessageSource() {
        if (MESSAGE_SOURCE == null) {
            synchronized (MessageUtils.class) {
                if (MESSAGE_SOURCE == null) {
                    MESSAGE_SOURCE = SpringUtils.getBean(MessageSource.class);
                }
            }
        }
        return MESSAGE_SOURCE;
    }

    /**
     * 按消息码解析当前语言环境下的文案。
     *
     * @param code 国际化消息码
     * @param args 文案占位符参数
     * @return 解析后的文案
     */
    public static String message(String code, Object... args) {
        return getMessageSource().getMessage(code, args, LocaleContextHolder.getLocale());
    }
}
