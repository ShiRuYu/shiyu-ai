package com.shiyu.ai.agent.contract.node;

import com.shiyu.ai.kernel.error.ControlFlowSignalException;

/**
 * 表示人工暂停请求已在节点边界生效，图执行应停下并等待恢复。
 *
 * <p>控制流信号：上层捕获后把运行置为暂停，不是业务拒绝。
 */
public final class PauseRequestedException extends ControlFlowSignalException {
    @java.io.Serial private static final long serialVersionUID = 1L;

    public PauseRequestedException() {
        super("EXECUTION_PAUSE_REQUESTED", "execution pause requested");
    }
}
