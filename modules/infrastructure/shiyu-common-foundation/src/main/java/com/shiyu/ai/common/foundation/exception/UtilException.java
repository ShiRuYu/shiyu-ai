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

    /**
     * serialVersionUID 属性，保存当前对象中的业务数据或协作依赖。
     */
    @Serial private static final long serialVersionUID = 8247610319171014183L;

    public UtilException(Throwable e) {
        super(e.getMessage(), e);
    }

    /**
     * 执行 Util 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param message 本次流程携带的事件或业务数据。
     */
    public UtilException(String message) {
        super(message);
    }

    /**
     * 执行 Util 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param message 本次流程携带的事件或业务数据。
     * @param throwable 用于完成本次业务处理的 throwable 参数。
     */
    public UtilException(String message, Throwable throwable) {
        super(message, throwable);
    }
}
