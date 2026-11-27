package com.shiyu.ai.common.foundation.exception.base;

import com.shiyu.ai.common.foundation.exception.BaseBizException;
import com.shiyu.ai.common.foundation.utils.MessageUtils;
import com.shiyu.ai.common.foundation.utils.StringUtils;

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

    /**
     * serialVersionUID 属性，保存当前对象中的业务数据或协作依赖。
     */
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
     * 执行 Base 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param module 用于完成本次业务处理的 module 参数。
     * @param code 用于定位或筛选目标业务对象的业务值。
     * @param args 用于完成本次业务处理的 args 参数。
     * @param defaultMessage 用于完成本次业务处理的 defaultMessage 参数。
     */
    public BaseException(String module, String code, Object[] args, String defaultMessage) {
        super(defaultMessage);
        this.module = module;
        this.messageCode = code;
        this.args = args;
        this.defaultMessage = defaultMessage;
    }

    /**
     * 执行 Base 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param module 用于完成本次业务处理的 module 参数。
     * @param code 用于定位或筛选目标业务对象的业务值。
     * @param args 用于完成本次业务处理的 args 参数。
     */
    public BaseException(String module, String code, Object[] args) {
        this(module, code, args, null);
    }

    /**
     * 执行 Base 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param module 用于完成本次业务处理的 module 参数。
     * @param defaultMessage 用于完成本次业务处理的 defaultMessage 参数。
     */
    public BaseException(String module, String defaultMessage) {
        this(module, null, null, defaultMessage);
    }

    /**
     * 执行 Base 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param code 用于定位或筛选目标业务对象的业务值。
     * @param args 用于完成本次业务处理的 args 参数。
     */
    public BaseException(String code, Object[] args) {
        this(null, code, args, null);
    }

    /**
     * 执行 Base 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param defaultMessage 用于完成本次业务处理的 defaultMessage 参数。
     */
    public BaseException(String defaultMessage) {
        this(null, null, null, defaultMessage);
    }

    /**
     * 查询 Base 相关业务数据，并返回处理结果。
     *
     * @return 返回 Base 相关操作生成的结果数据。
     */
    @Override
    public String getMessage() {
        String message = null;
        if (!StringUtils.isEmpty(messageCode)) {
            message = MessageUtils.message(messageCode, args);
        }
        if (message == null) {
            message = defaultMessage;
        }
        return message;
    }
}
