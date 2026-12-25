package com.shiyu.ai.common.event.api;

import com.shiyu.ai.kernel.event.DomainEventEnvelope;

/**
 * 领域事件发布入口：业务代码只依赖此接口，实际投递方式（进程内直发、JDBC outbox、Kafka）由引入的实现模块决定
 * （shiyu-common-event-spring 默认、shiyu-common-event-kafka 优先），调用方不感知。
 */
@FunctionalInterface
public interface DomainEventPublisher {

    /**
     * 把事件信封交给当前实现投递。持久化与重试语义随实现而异：进程内同步直发
     * 不落库，outbox 实现先随业务事务落表再 relay，且要求信封租户与当前租户作用域一致。
     *
     * @param event 待发布信封，含租户、用户、关联 ID、发生时间与事件本体
     */
    void publish(DomainEventEnvelope<?> event);
}
