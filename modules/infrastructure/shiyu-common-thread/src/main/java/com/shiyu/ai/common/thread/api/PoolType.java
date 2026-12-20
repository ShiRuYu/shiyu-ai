package com.shiyu.ai.common.thread.api;

/**
 * 线程池类型：决定工厂按何种线程模型与参数档位建池（核心/最大线程数、队列容量、
 * 是否调度/优先级队列、是否虚拟线程）。{@code code} 是配置与缓存键中使用的稳定标识，
 * 未知 code 由 {@link #fromCode(String)} 回落为 {@link #DEFAULT}。
 */
public enum PoolType {

    /** 默认线程池，适用于一般业务场景 */
    DEFAULT("default", "默认线程池"),

    /** CPU密集型任务线程池，线程数与CPU核心数相同 */
    CPU_INTENSIVE("cpuIntensive", "CPU密集型任务线程池"),

    /** IO密集型任务线程池，线程数通常是CPU核心数的2倍 */
    IO_INTENSIVE("ioIntensive", "IO密集型任务线程池"),

    /** 调度任务线程池，用于定时任务和延时任务 */
    SCHEDULED("scheduled", "调度任务线程池"),

    /** 虚拟线程池，使用Java 21+的虚拟线程技术 */
    VIRTUAL("virtual", "虚拟线程池"),

    /** 优先级任务线程池，支持任务优先级 */
    PRIORITY("priority", "优先级任务线程池"),

    /** 自定义线程池，由用户自定义配置 */
    CUSTOM("custom", "自定义线程池");

    /** 稳定编码：用于配置取值、池缓存键与线程命名，不随枚举常量改名而变。 */
    private final String code;
    /** 中文说明：仅用于日志与展示。 */
    private final String description;

    PoolType(String code, String description) {
        this.code = code;
        this.description = description;
    }

    /** 返回稳定编码。
     *
     * @return 编码，如 {@code cpuIntensive}，用于配置与缓存键
     */
    public String getCode() {
        return code;
    }

    /** 返回中文说明。
     *
     * @return 说明文字，如「CPU密集型任务线程池」，用于日志与展示
     */
    public String getDescription() {
        return description;
    }

    /**
     * 按编码反查线程池类型；无匹配（包括 {@code null}）时回落 {@link #DEFAULT}，不抛异常。
     *
     * @param code 线程池类型编码，如 {@code ioIntensive}
     * @return 匹配的类型，未匹配时为 {@link #DEFAULT}
     */
    public static PoolType fromCode(String code) {
        for (PoolType type : values()) {
            if (type.code.equals(code)) {
                return type;
            }
        }
        return DEFAULT;
    }
}
