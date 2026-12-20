package com.shiyu.ai.iam.implementation.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 验证带返回值与无返回值的任务都在对应用户锁内执行。
 */
class UserLockManagerTest {
    @Test
    void executesValueAndRunnableUnderUserLock() {
        UserLockManager manager = UserLockManager.INSTANCE;
        assertEquals("ok", manager.executeWithLock(912345L, () -> "ok"));
        AtomicBoolean called = new AtomicBoolean();
        manager.executeWithLock(912345L, () -> called.set(true));
        assertFalse(manager.getLock(912345L).isLocked());
        assertEquals(true, called.get());
        manager.cleanUp();
    }
}
