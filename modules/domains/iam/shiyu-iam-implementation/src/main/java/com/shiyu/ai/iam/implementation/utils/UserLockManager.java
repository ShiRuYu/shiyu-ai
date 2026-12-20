package com.shiyu.ai.iam.implementation.utils;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 定义 用户 Lock 可用的枚举值及其业务语义。
 */
public enum UserLockManager {
    INSTANCE;

    private final ConcurrentHashMap<Long, ReentrantLock> lockMap = new ConcurrentHashMap<>();

    /** 获取指定用户的锁 */
    public ReentrantLock getLock(Long userId) {
        return lockMap.computeIfAbsent(userId, k -> new ReentrantLock());
    }

    /** 获取锁并执行操作，自动释放 */
    public <T> T executeWithLock(Long userId, LockSupplier<T> supplier) {
        ReentrantLock lock = getLock(userId);
        lock.lock();
        try {
            return supplier.get();
        } finally {
            lock.unlock();
        }
    }

    /** 获取锁并执行操作（无返回值），自动释放 */
    public void executeWithLock(Long userId, Runnable runnable) {
        ReentrantLock lock = getLock(userId);
        lock.lock();
        try {
            runnable.run();
        } finally {
            lock.unlock();
        }
    }

    /** 清理空闲锁（定期调用，释放不再使用的锁对象） */
    public void cleanUp() {
        lockMap.entrySet().removeIf(e -> !e.getValue().isLocked());
    }

    /**
     * 在单个用户的锁内执行的带返回值操作，供 executeWithLock 调用；
     * 操作抛出的异常原样向上传播，锁由 executeWithLock 在 finally
     * 中释放。
     *
     * @param <T> 操作返回值类型
     */
    @FunctionalInterface
    public interface LockSupplier<T> {
        /**
         * 执行临界区操作。调用时已持有该用户的锁，同一用户的操作
         * 串行执行，不同用户互不阻塞。
         *
         * @return 操作的返回值，原样作为 executeWithLock 的结果
         */
        T get();
    }
}
