package com.shiyu.ai.agent.contract.node;

import com.shiyu.ai.kernel.error.ControlFlowSignalException;

/**
 * 表示节点在执行有副作用的操作前请求审批。
 *
 * <p>控制流信号：上层捕获后把运行置为等待审批，不是业务拒绝。
 */
public final class NodeApprovalRequiredException extends ControlFlowSignalException {
    @java.io.Serial private static final long serialVersionUID = 1L;

    private final String approvalId;

    public NodeApprovalRequiredException(String approvalId) {
        super("NODE_APPROVAL_REQUIRED", "tool approval is required");
        if (approvalId == null || approvalId.isBlank()) {
            throw new IllegalArgumentException("approvalId is required");
        }
        this.approvalId = approvalId;
    }

    public String approvalId() {
        return approvalId;
    }
}
