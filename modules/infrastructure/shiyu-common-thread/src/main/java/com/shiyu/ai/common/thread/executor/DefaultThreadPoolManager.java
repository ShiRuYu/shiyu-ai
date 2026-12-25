package com.shiyu.ai.common.thread.executor;

import com.shiyu.ai.common.thread.api.ExecutorFactory;
import com.shiyu.ai.common.thread.api.PoolType;
import com.shiyu.ai.common.thread.api.TaskDecorator;
import com.shiyu.ai.common.thread.api.ThreadPoolManager;
import com.shiyu.ai.common.thread.config.ThreadingProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.*;

/**
 * 默认线程池管理器：以「类型编码:池名」为键缓存执行器，同一键只建一次；
 * 每个执行器外层套 {@link SafeExecutorService}，提交的任务统一经装饰链包装。
 * {@link #shutdownAll()} 逐池优雅停机（每池最多等 30 秒后强制关闭）。
 */
public class DefaultThreadPoolManager implements ThreadPoolManager {

    private static final Logger logger = LoggerFactory.getLogger(DefaultThreadPoolManager.class);

    /** 线程池存储映射 */
    private final Map<String, ExecutorService> executorMap = new ConcurrentHashMap<>();

    /** 线程池工厂 */
    private final ExecutorFactory executorFactory;

    /** 任务装饰链，新建执行器时套在其外层。 */
    private final TaskDecorator taskDecorator;

    /** 托管线程池配置，按池名查类型时用。 */
    private final ThreadingProperties properties;

    /**
     * 无配置构造：池参数全部按类型档位推导。
     *
     * @param taskDecorator 任务装饰链，套在每个新建执行器外层
     */
    public DefaultThreadPoolManager(TaskDecorator taskDecorator) {
        this(new ThreadingProperties(), taskDecorator);
    }

    /**
     * 按配置构造，内部以 {@link DefaultExecutorFactory} 建池。
     *
     * @param properties 托管线程池配置，含各命名池的类型与参数覆盖
     * @param taskDecorator 任务装饰链，套在每个新建执行器外层
     */
    public DefaultThreadPoolManager(ThreadingProperties properties, TaskDecorator taskDecorator) {
        this(new DefaultExecutorFactory(properties), taskDecorator, properties);
    }

    /**
     * 指定建池工厂构造，池类型查询走空配置（按名取池一律默认类型）。
     *
     * @param executorFactory 建池工厂
     * @param taskDecorator 任务装饰链，套在每个新建执行器外层
     */
    public DefaultThreadPoolManager(ExecutorFactory executorFactory, TaskDecorator taskDecorator) {
        this(executorFactory, taskDecorator, new ThreadingProperties());
    }

    /**
     * 全参构造，其余构造最终都委托到这里。
     *
     * @param executorFactory 建池工厂，缓存未命中时按类型与池名新建执行器
     * @param taskDecorator 任务装饰链，套在每个新建执行器外层
     * @param properties 托管线程池配置，按池名查类型时用
     */
    public DefaultThreadPoolManager(
            ExecutorFactory executorFactory,
            TaskDecorator taskDecorator,
            ThreadingProperties properties) {
        this.executorFactory = executorFactory;
        this.taskDecorator = taskDecorator;
        this.properties = properties;
    }

    /**
     * 按池名取执行器：类型取配置中该池声明的类型，未配置或类型为空时用默认类型。
     *
     * @param name 池名，与配置 {@code shiyu.thread.pools} 的键对应
     * @return 缓存的执行器，首次访问时创建
     */
    @Override
    public ExecutorService getExecutor(String name) {
        ThreadingProperties.PoolProperties pool = properties.getPools().get(name);
        PoolType poolType =
                pool == null || pool.getType() == null ? PoolType.DEFAULT : pool.getType();
        return getExecutor(poolType, name);
    }

    /**
     * 按池名窥探已创建的执行器，不触发创建：定位口径与 {@link #getPoolInfo}
     * 相同（完整缓存键、配置口径键优先，其次「:池名」后缀匹配）；同名多类型
     * 且配置口径未命中时不任选其一，返回空，避免观测方把指标记到错的池上。
     *
     * @param name 池名（裸池名，或完整的「类型编码:池名」缓存键）
     * @return 已创建的执行器，未创建或同名多池无法唯一确定时为空
     */
    @Override
    public Optional<ExecutorService> findExecutor(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        List<Map.Entry<String, ExecutorService>> matches = findPools(name);
        return matches.size() == 1
                ? Optional.of(matches.get(0).getValue())
                : Optional.empty();
    }

    /**
     * 按类型取执行器，池名取类型编码（如 {@code ioIntensive}），同类型共用一个池。
     *
     * @param poolType 线程池类型
     * @return 缓存的执行器，首次访问时创建
     */
    @Override
    public ExecutorService getExecutor(PoolType poolType) {
        return getExecutor(poolType, poolType.getCode());
    }

    /**
     * 按「类型+池名」取执行器：缓存未命中时经工厂新建、套上装饰链后入缓存，
     * 并发首访只建一个。同名不同类型的池互不共享。
     *
     * @param poolType 线程池类型，决定建池档位
     * @param name 池名，用于查配置覆盖项与线程命名
     * @return 缓存的执行器
     */
    @Override
    public ExecutorService getExecutor(PoolType poolType, String name) {
        String key = poolType.getCode() + ":" + name;
        return executorMap.computeIfAbsent(
                key,
                k -> {
                    ExecutorService executor = executorFactory.createExecutor(poolType, name);
                    logger.info("创建线程池: {}, 类型: {}", name, poolType.getDescription());
                    return new SafeExecutorService(executor, taskDecorator);
                });
    }

    /**
     * 取默认类型执行器（池名为 {@code default}），与按默认类型取池共用同一实例。
     *
     * @return 缓存的默认执行器，首次访问时创建
     */
    @Override
    public ExecutorService getDefaultExecutor() {
        return getExecutor(PoolType.DEFAULT);
    }

    /** 关闭所有线程池 */
    public void shutdownAll() {
        executorMap.forEach(
                (name, executor) -> {
                    try {
                        if (executor != null) {
                            executor.shutdown();
                            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                                logger.warn("线程池 {} 在30秒内未能正常关闭，强制关闭", name);
                                executor.shutdownNow();
                            }
                            logger.info("线程池 {} 已关闭", name);
                        }
                    } catch (InterruptedException e) {
                        logger.error("关闭线程池 {} 时被中断", name, e);
                        Thread.currentThread().interrupt();
                    }
                });
        executorMap.clear();
    }

    /**
     * 获取线程池信息。缓存键是「类型编码:池名」，而入参是裸池名，故按裸池名解析：
     * 先按 {@link #getExecutor(String)} 的口径（配置声明的类型，未配置用默认类型）拼键直查，
     * 未命中再匹配全部键的「:池名」后缀（覆盖以显式类型建池的情况）；
     * 入参本身是完整缓存键时也直查命中。同名多类型且配置口径未命中时逐池列出，不任选其一。
     * 缓存值是 {@link SafeExecutorService} 包装，须解包到委托池才能读到池参数；
     * 委托不是 {@link ThreadPoolExecutor}（如虚拟线程池）或池不存在时返回不可用。
     *
     * @param name 线程池名称（裸池名，或完整的「类型编码:池名」缓存键）
     * @return 线程池信息；无此池或池参数不可读时为「线程池信息不可用」
     */
    public String getPoolInfo(String name) {
        if (name == null || name.isBlank()) {
            return "线程池信息不可用";
        }
        List<Map.Entry<String, ExecutorService>> matches = findPools(name);
        if (matches.isEmpty()) {
            return "线程池信息不可用";
        }
        if (matches.size() == 1) {
            return describePool(matches.get(0).getValue());
        }
        StringBuilder info = new StringBuilder();
        for (Map.Entry<String, ExecutorService> match : matches) {
            if (!info.isEmpty()) {
                info.append('\n');
            }
            info.append(match.getKey()).append(": ").append(describePool(match.getValue()));
        }
        return info.toString();
    }

    /**
     * 按裸池名在缓存中定位池：完整键直查与配置口径键优先，其次全部键的后缀匹配（按缓存键排序，
     * 保证同名多类型时输出顺序稳定）。
     *
     * @param name 裸池名或完整缓存键
     * @return 命中的缓存条目；无命中为空列表
     */
    private List<Map.Entry<String, ExecutorService>> findPools(String name) {
        ExecutorService exact = executorMap.get(name);
        if (exact != null) {
            return List.of(Map.entry(name, exact));
        }
        ThreadingProperties.PoolProperties pool = properties.getPools().get(name);
        PoolType poolType =
                pool == null || pool.getType() == null ? PoolType.DEFAULT : pool.getType();
        String configuredKey = poolType.getCode() + ":" + name;
        ExecutorService configured = executorMap.get(configuredKey);
        if (configured != null) {
            return List.of(Map.entry(configuredKey, configured));
        }
        String suffix = ":" + name;
        return executorMap.entrySet().stream()
                .filter(entry -> entry.getKey().endsWith(suffix))
                .sorted(Comparator.comparing(Map.Entry::getKey))
                .toList();
    }

    /**
     * 格式化单个池的参数，入参为缓存中的包装执行器时先解包。
     *
     * @param executor 缓存中的执行器（通常为 {@link SafeExecutorService}）
     * @return 池参数文本；委托不是 {@link ThreadPoolExecutor} 时为「线程池信息不可用」
     */
    private String describePool(ExecutorService executor) {
        ExecutorService delegate =
                executor instanceof SafeExecutorService safe ? safe.getDelegate() : executor;
        if (delegate instanceof ThreadPoolExecutor pool) {
            return String.format(
                    "线程池信息: [核心线程数: %d, 最大线程数: %d, 活跃线程数: %d, 队列大小: %d, 已完成任务数: %d]",
                    pool.getCorePoolSize(),
                    pool.getMaximumPoolSize(),
                    pool.getActiveCount(),
                    pool.getQueue().size(),
                    pool.getCompletedTaskCount());
        }
        return "线程池信息不可用";
    }
}
