package com.shiyu.ai.common.foundation.exception.base;

import com.shiyu.ai.common.foundation.exception.BaseBizException;
import com.shiyu.ai.common.foundation.utils.SpringUtils;
import com.shiyu.ai.common.foundation.utils.StringUtils;

import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.io.Serial;

/**
 * 带国际化消息码的业务异常，是 {@link BaseBizException} 的一个分支。
 *
 * <p>与通用业务异常的区别只在消息来源：本类型用字符串消息码（{@code messageCode}）
 * 在消息源里解析出面向用户的文案，而不是直接写死消息文本。整型业务码 {@code code}
 * 本分支恒为 null（见父类），两个全局异常处理器按消息码分支处理，不按整型码映射。
 *
 * <p>字段名为 {@code messageCode} 而不是 {@code code}，是因为父类已有整型
 * {@code getCode()}，Lombok 不能再为字符串码生成同名方法。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@SuppressWarnings("serial")
public class BaseException extends BaseBizException {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 所属模块 */
    private String module;

    /** 国际化消息码 */
    private String messageCode;

    /** 错误码对应的参数 */
    private Object[] args;

    /** 错误消息 */
    private String defaultMessage;

    /**
     * 全字段构造：模块、国际化消息码、消息参数与兜底消息。
     *
     * @param module 所属模块标识，可为 null
     * @param code 国际化消息码，可为 null
     * @param args 消息占位符参数，可为 null
     * @param defaultMessage 消息码解析不到文案时的兜底消息，可为 null
     */
    public BaseException(String module, String code, Object[] args, String defaultMessage) {
        super(defaultMessage);
        this.module = module;
        this.messageCode = code;
        this.args = args;
        this.defaultMessage = defaultMessage;
    }

    /**
     * 以模块、消息码与参数构造，无兜底消息。
     *
     * @param module 所属模块标识
     * @param code 国际化消息码
     * @param args 消息占位符参数
     */
    public BaseException(String module, String code, Object[] args) {
        this(module, code, args, null);
    }

    /**
     * 以模块与兜底消息构造，不走消息码解析。
     *
     * @param module 所属模块标识
     * @param defaultMessage 直接展示的错误消息
     */
    public BaseException(String module, String defaultMessage) {
        this(module, null, null, defaultMessage);
    }

    /**
     * 以消息码与参数构造，不标注所属模块。
     *
     * @param code 国际化消息码
     * @param args 消息占位符参数
     */
    public BaseException(String code, Object[] args) {
        this(null, code, args, null);
    }

    /**
     * 以兜底消息构造，不走消息码解析。
     *
     * @param defaultMessage 直接展示的错误消息
     */
    public BaseException(String defaultMessage) {
        this(null, null, null, defaultMessage);
    }

    /**
     * 解析面向用户的错误消息：优先按消息码从消息源取文案，取不到时回退兜底消息。
     *
     * @return 解析后的消息；两者皆无时为 null
     */
    @Override
    public String getMessage() {
        String message = null;
        if (!StringUtils.isEmpty(messageCode)) {
            message =
                        SpringUtils.getBean(MessageSource.class)
                                .getMessage(messageCode, args, LocaleContextHolder.getLocale());
        }
        if (message == null) {
            message = defaultMessage;
        }
        return message;
    }
}
