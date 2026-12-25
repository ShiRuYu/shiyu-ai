package com.shiyu.ai.common.event.publisher;

import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import org.springframework.context.ApplicationEventPublisher;

/**
 * spring 实现的默认发布器：不落库、不经 broker，直接把信封发到 Spring 事件总线由同进程
 * 监听器同步接收；无持久化与重试，进程重启会丢失尚未处理完的事件。
 */
public final class InProcessEventPublisher implements DomainEventPublisher {

    /**
     * Spring 应用事件发布器，信封的实际投递通道。
     */
    private final ApplicationEventPublisher publisher;

    /**
     * 保存 Spring 事件发布器作为投递通道。
     *
     * @param publisher Spring 应用事件发布器
     */
    public InProcessEventPublisher(ApplicationEventPublisher publisher) {
        this.publisher = publisher;
    }

    /**
     * 把信封原样发到 Spring 事件总线；不做租户校验与持久化，监听器抛出的异常
     * 直接向调用方传播。
     *
     * @param event 待派发的事件信封
     */
    @Override
    public void publish(DomainEventEnvelope<?> event) {
        publisher.publishEvent(event);
    }
}
