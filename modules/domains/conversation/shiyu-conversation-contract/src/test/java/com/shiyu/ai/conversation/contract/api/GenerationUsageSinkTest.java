package com.shiyu.ai.conversation.contract.api;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * 校验未装配治理实现时 GenerationUsageSink 显式失败，而不是静默丢用量。
 *
 * <p>此前 completed 单参数版是静默 no-op：调用方传了运行记录却未传租户与所有者，
 * 用量无归属可记，只能丢弃。现在单参数版显式失败，强制调用方走三参数版；
 * 三参数版默认委托给单参数版，因此未实现任何一版的接收方同样显式失败。
 * failed 仍是 best-effort 默认（见接口 Javadoc），本测试将其锁定为文档行为。
 */
class GenerationUsageSinkTest {

    private static final GenerationUsageSink UNCONFIGURED = new GenerationUsageSink() {};

    private static final GenerationRun RUN =
            new GenerationRun(
                    "g1",
                    "c1",
                    "m-in",
                    "m-out",
                    null,
                    "test",
                    "model",
                    GenerationStatus.COMPLETED,
                    10,
                    20,
                    100,
                    null,
                    0,
                    false,
                    1,
                    Instant.now(),
                    Instant.now());

    @Test
    void unconfiguredCompletedWithoutOwnerFailsLoudlyInsteadOfDroppingUsage() {
        assertThrows(UnsupportedOperationException.class, () -> UNCONFIGURED.completed(RUN));
    }

    @Test
    void unconfiguredCompletedWithOwnerFailsLoudlyThroughDelegation() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> UNCONFIGURED.completed(RUN, new TenantId(7), new UserId(8)));
    }

    @Test
    void failedRemainsBestEffortAndDoesNotThrow() {
        // 有意保留的默认：失败用量记录不是强约束，接收方可以忽略。
        // 锁定该行为，防止未来有人误以为 failed 一定会记录用量。
        assertDoesNotThrow(() -> UNCONFIGURED.failed(RUN));
    }
}
