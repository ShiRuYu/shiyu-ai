package com.shiyu.ai.kernel.event;

/**
 * 领域事件标记接口：事件本体只须给出稳定的 eventType，租户、用户、关联 ID 等
 * 信封信息由 DomainEventEnvelope 承载。
 */
@FunctionalInterface
public interface DomainEvent {

    /**
     * 事件类型名：outbox 行与订阅方按它分发、解析 payload，发布后不得改名。
     *
     * @return 稳定的事件类型字符串
     */
    String eventType();
}
