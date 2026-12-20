package com.shiyu.ai.common.foundation.exception;

import java.io.Serial;

/**
 * 工具类抛出的业务异常，是 {@link BaseBizException} 的一个分支。
 *
 * <p>此前直接继承 {@link RuntimeException}，与业务异常体系是平行的一轨；现收敛到
 * 同一根之下。行为变化：此前它会落到全局处理器的通用 500 分支（"服务器内部错误"），
 * 现按业务异常处理——无业务码时返回业务错误码加原始消息。当前仓内已无生产抛出点
 * （原唯一抛出点 SqlUtil 已随零调用工具类清理一并删除），生产行为不受影响。
 */
public class UtilException extends BaseBizException {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 8247610319171014183L;

    public UtilException(Throwable e) {
        super(e.getMessage(), e);
    }

    /**
     * 以错误消息构造工具类异常。
     *
     * @param message 工具失败说明
     */
    public UtilException(String message) {
        super(message);
    }

    /**
     * 以错误消息与根因构造工具类异常。
     *
     * @param message 工具失败说明
     * @param throwable 引起本异常的底层异常
     */
    public UtilException(String message, Throwable throwable) {
        super(message, throwable);
    }
}
