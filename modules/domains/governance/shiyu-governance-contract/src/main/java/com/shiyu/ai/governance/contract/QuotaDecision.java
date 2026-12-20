package com.shiyu.ai.governance.contract;

/**
 * 配额预留的裁决结果，由 {@link QuotaGovernance#reserve} 返回。
 *
 * @param allowed 是否放行
 * @param errorCode 拒绝原因码（如 QUOTA_RPM、QUOTA_CONCURRENT、QUOTA_TOKENS）；放行时为 null，
 *     拒绝时必填
 * @param reservationId 预留标识，结算/释放时回传；放行时必须为正，拒绝时必须为 0
 */
public record QuotaDecision(boolean allowed, String errorCode, long reservationId) {
    public QuotaDecision {
        if (allowed && reservationId <= 0) {
            throw new IllegalArgumentException("an allowed decision must have a reservation id");
        }
        if (!allowed && reservationId != 0) {
            throw new IllegalArgumentException("a denied decision must not have a reservation id");
        }
        if (!allowed && (errorCode == null || errorCode.isBlank())) {
            throw new IllegalArgumentException("a denied decision must have an error code");
        }
    }
}
