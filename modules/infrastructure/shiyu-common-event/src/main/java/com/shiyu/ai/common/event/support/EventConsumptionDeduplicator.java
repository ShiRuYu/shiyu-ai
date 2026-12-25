package com.shiyu.ai.common.event.support;

/**
 * 事件消费幂等去重契约：以 (consumer, eventId) 为键登记消费，首次登记成功才
 * 放行处理，重复投递被挡下。不同消费组互不影响，同一事件可被多个消费者各
 * 处理一次。实现由事件实现模块提供（spring 实现为 JDBC inbox 表）。
 */
public interface EventConsumptionDeduplicator {

    /**
     * 登记 (consumer, eventId) 并判断该消费者是否首次见到：首次返回 true，
     * 调用方应处理该事件；重复或参数空白返回 false，调用方应跳过。注意登记
     * 即占位，处理失败后重投也会被判为重复。
     *
     * @param consumer 消费组标识
     * @param eventId 事件信封的唯一标识
     * @return true 表示该消费者首次见到、应处理；false 表示重复或无效、应跳过
     */
    boolean firstSeen(String consumer, String eventId);

    /**
     * 以默认消费组登记，兼容单消费者场景。
     *
     * @param eventId 事件信封的唯一标识
     * @return true 表示首次见到、应处理；false 表示重复或无效、应跳过
     */
    default boolean firstSeen(String eventId) {
        return firstSeen("default", eventId);
    }
}
