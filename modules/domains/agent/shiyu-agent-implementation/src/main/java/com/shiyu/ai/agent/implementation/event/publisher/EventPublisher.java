package com.shiyu.ai.agent.implementation.event.publisher;
import com.shiyu.ai.agent.implementation.event.model.DomainEvent;

import lombok.extern.slf4j.Slf4j;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * 领域事件发布入口：把 {@code DomainEvent} 转交 Spring 的 {@code ApplicationEventPublisher}，
 * 监听器以 {@code @EventListener} 接收、是否异步由监听器上的 {@code @Async} 决定。
 */
@Slf4j
@Component
public class EventPublisher {

    /** Spring 应用事件发布器。 */
    private final ApplicationEventPublisher springEventPublisher;

    /**
     * 创建发布器。
     *
     * @param springEventPublisher Spring 应用事件发布器
     */
    public EventPublisher(ApplicationEventPublisher springEventPublisher) {
        this.springEventPublisher = springEventPublisher;
    }

    /**
     * 记录事件类型与标识后同步发布事件，监听器的异步执行不阻塞本方法返回。
     *
     * @param event 待发布的领域事件
     */
    public void publish(DomainEvent event) {
        log.debug("发布事件: type={}, eventId={}", event.getEventType(), event.getEventId());
        springEventPublisher.publishEvent(event);
    }
}
