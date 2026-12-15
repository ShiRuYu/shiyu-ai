package com.shiyu.ai.agent.contract.node;

/** 表示人工暂停请求已在节点边界生效，图执行应停下并等待恢复。 */
public final class PauseRequestedException extends RuntimeException {
    @java.io.Serial private static final long serialVersionUID = 1L;

    public PauseRequestedException() {
        super("execution pause requested");
    }
}
