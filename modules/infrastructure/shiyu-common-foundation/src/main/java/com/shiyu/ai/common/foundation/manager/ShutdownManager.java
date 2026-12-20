package com.shiyu.ai.common.foundation.manager;

import com.shiyu.ai.common.foundation.utils.Threads;

import jakarta.annotation.PreDestroy;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * 应用关闭时统一停掉容器内全部 {@link ExecutorService} 线程池的生命周期组件。
 */
@Slf4j
@Component
public class ShutdownManager {

    /** 容器内全部线程池，应用关闭时逐个停掉。 */
    private final List<ExecutorService> executorServices;

    /**
     * 注入容器内全部线程池 Bean，关闭时逐个停掉。
     *
     * @param executorServices 待托管关闭的线程池列表
     */
    public ShutdownManager(List<ExecutorService> executorServices) {
        this.executorServices = executorServices;
    }

    /** 容器销毁前逐个优雅关闭线程池；单个失败只记日志，不阻断其余关闭。 */
    @PreDestroy
    public void destroy() {
        shutdownAsyncManager();
    }

    /** 停止所有后台线程池 */
    private void shutdownAsyncManager() {
        for (ExecutorService executor : executorServices) {
            try {
                log.info("====关闭后台任务线程池: {}====", executor);
                Threads.shutdownAndAwaitTermination(executor);
            } catch (Exception e) {
                log.error(
                        "Shutdown hook failed: errorType={}, errorMessageLength={}",
                        e.getClass().getSimpleName(),
                        e.getMessage() == null ? 0 : e.getMessage().length());
            }
        }
    }
}
