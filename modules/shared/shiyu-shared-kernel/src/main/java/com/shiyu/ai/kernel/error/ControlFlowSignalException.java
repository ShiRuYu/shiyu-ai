package com.shiyu.ai.kernel.error;

/**
 * 控制流信号异常：审批等待、人工暂停、执行取消、全局超时、领取权失效等
 * 「用异常中断当前推进、由上层按信号收尾」的内部信号，不是面向调用方的
 * 业务拒绝。
 *
 * <p>它挂在 {@link DomainException} 树下只是为了全仓异常只有一棵树
 * （kernel 为根，foundation 的 {@code BaseBizException} 与各域自建异常
 * 都是其分支），不表示它携带可对外映射的业务错误码：信号本应被上层
 * 捕获并翻译为暂停/取消/终态等状态，若意外逃逸到 HTTP 边界，全局
 * 处理器按未预期异常返回 500 通用文案，与此前直接继承
 * {@link RuntimeException} 时的映射一致，不回显信号消息。
 */
public abstract class ControlFlowSignalException extends DomainException {

    /** 序列化版本号。 */
    private static final long serialVersionUID = 1L;

    /**
     * 以稳定信号码与说明构造控制流信号。
     *
     * @param code 机器可读信号码，非空非空白（如 {@code EXECUTION_PAUSE_REQUESTED}）
     * @param message 信号说明，可为 null（无说明的纯信号）
     */
    protected ControlFlowSignalException(String code, String message) {
        super(code, message);
    }

    /**
     * 以稳定信号码、说明与根因构造控制流信号。
     *
     * @param code 机器可读信号码，非空非空白
     * @param message 信号说明，可为 null
     * @param cause 触发信号的底层异常
     */
    protected ControlFlowSignalException(String code, String message, Throwable cause) {
        super(code, message, cause);
    }
}
