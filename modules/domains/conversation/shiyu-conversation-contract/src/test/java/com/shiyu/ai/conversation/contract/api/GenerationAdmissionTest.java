package com.shiyu.ai.conversation.contract.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * 校验未装配治理实现时 GenerationAdmission 显式失败，而不是静默放行配额操作。
 *
 * <p>此前 reserve/settle/release 是静默 no-op、renew 默认返回 true：GenerationRunner
 * 在未注入治理 Bean 时用匿名空实现兜底，生成会在无配额约束下跑完、用量随之丢失。
 * 现在空实现的第一步调用即抛 UnsupportedOperationException，缺失装配在启动生成时
 * 立刻暴露。
 */
class GenerationAdmissionTest {

    private static final GenerationAdmission UNCONFIGURED = new GenerationAdmission() {};

    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(7), new UserId(8), false);

    private static final GenerationRun RUN =
            new GenerationRun(
                    "g1",
                    "c1",
                    "m-in",
                    "m-out",
                    null,
                    "test",
                    "model",
                    GenerationStatus.CREATED,
                    0,
                    0,
                    0,
                    null,
                    0,
                    false,
                    1,
                    Instant.now(),
                    Instant.now());

    @Test
    void unconfiguredReserveFailsLoudlyInsteadOfSilentlyAllowing() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> UNCONFIGURED.reserve(ACTOR, RUN, 100));
    }

    @Test
    void unconfiguredRenewFailsLoudlyInsteadOfPretendingSuccess() {
        assertThrows(UnsupportedOperationException.class, () -> UNCONFIGURED.renew(ACTOR, RUN));
    }

    @Test
    void unconfiguredSettleFailsLoudlyInsteadOfDroppingUsage() {
        assertThrows(UnsupportedOperationException.class, () -> UNCONFIGURED.settle(ACTOR, RUN));
    }

    @Test
    void unconfiguredReleaseFailsLoudlyInsteadOfLeakingReservation() {
        assertThrows(UnsupportedOperationException.class, () -> UNCONFIGURED.release(ACTOR, RUN));
    }

    @Test
    void renewalIntervalKeepsItsDocumentedDefaultCadence() {
        assertEquals(60_000L, UNCONFIGURED.renewalIntervalMillis());
    }
}
