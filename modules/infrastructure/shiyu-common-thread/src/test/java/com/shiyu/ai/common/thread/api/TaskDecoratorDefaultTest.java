package com.shiyu.ai.common.thread.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.thread.context.CompositeTaskDecorator;
import com.shiyu.ai.common.thread.context.ContextTaskDecorator;
import com.shiyu.ai.common.thread.context.TaskContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * 验证 TaskDecorator 的默认方法：装饰必须真正包住任务体，而不是只装饰一个空任务。
 */
class TaskDecoratorDefaultTest {

    @AfterEach
    void tearDown() {
        TaskContext.clear();
    }

    /** 只实现 decorate(Runnable) 的记录型装饰器：在任务体执行期间立一个标记。 */
    static final class FlagDecorator implements TaskDecorator {
        final ThreadLocal<Boolean> inside = ThreadLocal.withInitial(() -> false);

        @Override
        public Runnable decorate(Runnable runnable) {
            return () -> {
                inside.set(true);
                try {
                    runnable.run();
                } finally {
                    inside.set(false);
                }
            };
        }
    }

    /** 在 decorate(Runnable) 调用时捕获一个标记，供任务体内读取。 */
    static final class CapturingDecorator implements TaskDecorator {
        final ThreadLocal<String> tag = new ThreadLocal<>();
        final ThreadLocal<String> seenInTask = new ThreadLocal<>();

        @Override
        public Runnable decorate(Runnable runnable) {
            String captured = tag.get();
            return () -> {
                seenInTask.set(captured);
                runnable.run();
            };
        }
    }

    @Test
    void defaultDecorateCallableWrapsTaskBody() throws Exception {
        FlagDecorator decorator = new FlagDecorator();
        AtomicBoolean seenInside = new AtomicBoolean(false);
        Callable<String> task =
                () -> {
                    seenInside.set(decorator.inside.get());
                    return "ok";
                };
        assertEquals("ok", decorator.decorate(task).call());
        assertTrue(seenInside.get(), "装饰应在任务体执行期间生效");
    }

    @Test
    void defaultDecorateSupplierWrapsTaskBody() {
        FlagDecorator decorator = new FlagDecorator();
        AtomicBoolean seenInside = new AtomicBoolean(false);
        Supplier<String> task =
                () -> {
                    seenInside.set(decorator.inside.get());
                    return "ok";
                };
        assertEquals("ok", decorator.decorate(task).get());
        assertTrue(seenInside.get(), "装饰应在任务体执行期间生效");
    }

    @Test
    void defaultDecorateCallablePropagatesCheckedException() {
        FlagDecorator decorator = new FlagDecorator();
        Callable<String> task =
                () -> {
                    throw new Exception("boom");
                };
        Exception thrown =
                assertThrows(Exception.class, () -> decorator.decorate(task).call());
        assertEquals("boom", thrown.getMessage());
    }

    @Test
    void defaultDecorateSupplierPropagatesRuntimeException() {
        FlagDecorator decorator = new FlagDecorator();
        Supplier<String> task =
                () -> {
                    throw new IllegalStateException("boom");
                };
        assertThrows(IllegalStateException.class, () -> decorator.decorate(task).get());
    }

    @Test
    void decorationIsCapturedAtDecorateTimeNotRunTime() throws Exception {
        CapturingDecorator decorator = new CapturingDecorator();
        decorator.tag.set("submit");
        Callable<String> task = () -> decorator.seenInTask.get();
        Callable<String> decorated = decorator.decorate(task);
        // 装饰完成后再改标记：任务体内应看到装饰时捕获的值
        decorator.tag.set("other");
        assertEquals("submit", decorated.call());
    }

    @Test
    void contextDecoratorSupplierUsesDefaultWithoutLosingContext() {
        TenantScope.set(new TenantId(7L));
        UserContext user = new UserContext();
        user.setUserId(42L);
        UserContextHolder.setContext(user);

        // ContextTaskDecorator 与 CompositeTaskDecorator 都没有 override decorate(Supplier)，
        // 走修复后的默认方法也必须把提交线程的上下文带进任务体
        for (TaskDecorator decorator :
                List.of(
                        new ContextTaskDecorator(),
                        new CompositeTaskDecorator(List.of(new ContextTaskDecorator())))) {
            Supplier<Long> task = () -> TenantScope.require().value();
            assertEquals(7L, decorator.decorate(task).get());
            Supplier<Long> userTask = () -> UserContextHolder.getUserId();
            assertEquals(42L, decorator.decorate(userTask).get());
        }
    }

    @Test
    void decoratingNullTaskFailsFast() {
        FlagDecorator decorator = new FlagDecorator();
        assertThrows(
                NullPointerException.class,
                () -> decorator.decorate((Callable<String>) null));
        assertThrows(
                NullPointerException.class,
                () -> decorator.decorate((Supplier<String>) null));
    }
}
