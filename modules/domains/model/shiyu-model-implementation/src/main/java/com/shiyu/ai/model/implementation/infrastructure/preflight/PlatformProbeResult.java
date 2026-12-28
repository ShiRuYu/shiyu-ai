package com.shiyu.ai.model.implementation.infrastructure.preflight;

import com.shiyu.ai.model.contract.model.ChatErrorCode;

/**
 * 一次平台连通性探活的结果：是否可达、失败原因与稳定错误分类。
 *
 * <p>reason 是可直接展示给前端的中文原因（如连接超时、凭据无效），
 * 不含 API Key、响应体等敏感或不可控内容。
 *
 * @param reachable 平台是否可达且凭据可用
 * @param reason 失败原因，成功时为 null
 * @param errorCode 失败的稳定错误分类，成功时为 null
 */
public record PlatformProbeResult(boolean reachable, String reason, ChatErrorCode errorCode) {

    /** 探活成功。 */
    public static PlatformProbeResult ok() {
        return new PlatformProbeResult(true, null, null);
    }

    /**
     * 探活失败。
     *
     * @param reason 可展示的失败原因
     * @param errorCode 稳定错误分类
     * @return 失败结果
     */
    public static PlatformProbeResult failed(String reason, ChatErrorCode errorCode) {
        return new PlatformProbeResult(false, reason, errorCode);
    }
}
