package com.shiyu.ai.memory.contract.model;

/**
 * 记忆事件入库时的确认策略，决定新事件的初始状态。
 *
 * <p>三档语义互不相同：{@link #REQUIRED} 一律先落候选待人工确认；
 * {@link #DISABLED} 关闭确认、直接生效；{@link #AUTO} 按置信度自动判定，
 * 达到 {@link #AUTO_CONFIRM_CONFIDENCE_THRESHOLD} 直接生效，否则落候选待确认。
 */
public enum ConfirmationPolicy {
    /** 自动判定：置信度达标直接生效，未达标落候选等待确认。 */
    AUTO,
    /** 必须确认：无论置信度多高都先落候选，确认后才生效。 */
    REQUIRED,
    /** 关闭确认：不经确认直接生效，置信度不参与判定。 */
    DISABLED;

    /** AUTO 策略免确认生效的最低置信度（含）。 */
    public static final double AUTO_CONFIRM_CONFIDENCE_THRESHOLD = 0.8d;

    /**
     * 按本策略与事件置信度判定入库初始状态。
     *
     * @param confidence 事件置信度，约定区间 0 到 1；NaN 或负数视为未达标
     * @return 直接生效返回 {@link MemoryEventStatus#ACTIVE}，
     *         需要等待确认返回 {@link MemoryEventStatus#CANDIDATE}
     */
    public MemoryEventStatus initialStatus(double confidence) {
        return switch (this) {
            case REQUIRED -> MemoryEventStatus.CANDIDATE;
            case DISABLED -> MemoryEventStatus.ACTIVE;
            case AUTO -> confidence >= AUTO_CONFIRM_CONFIDENCE_THRESHOLD
                    ? MemoryEventStatus.ACTIVE
                    : MemoryEventStatus.CANDIDATE;
        };
    }
}
