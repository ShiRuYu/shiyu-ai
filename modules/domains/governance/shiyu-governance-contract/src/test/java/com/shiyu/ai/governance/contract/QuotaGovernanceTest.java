package com.shiyu.ai.governance.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.kernel.context.ActorContext;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * 校验 QuotaGovernance 不再提供任何可能误导实现方的默认方法。
 *
 * <p>引用版预留/续期/结算/释放与续期间隔都曾是默认实现：renew 默认返回 false、引用版
 * settle/release 默认抛 UnsupportedOperationException、引用版 reserve 默认丢弃引用
 * 回落到无引用版。新实现编译通过、运行时才暴露问题。本测试用反射锁定“零默认方法”，
 * 防止今后有人再加一个“方便”的默认实现把问题带回来。
 */
class QuotaGovernanceTest {

    @Test
    void interfaceDeclaresNoDefaultMethods() {
        Set<String> defaults =
                Arrays.stream(QuotaGovernance.class.getDeclaredMethods())
                        .filter(Method::isDefault)
                        .map(Method::getName)
                        .collect(Collectors.toSet());
        assertTrue(
                defaults.isEmpty(),
                "QuotaGovernance must not declare default methods, found: " + defaults);
    }

    @Test
    void abstractMethodSetIsExactlyTheQuotaSurface() {
        Set<String> abstractMethods =
                Arrays.stream(QuotaGovernance.class.getDeclaredMethods())
                        .filter(m -> Modifier.isAbstract(m.getModifiers()))
                        .map(QuotaGovernanceTest::signature)
                        .collect(Collectors.toSet());
        assertEquals(
                Set.of(
                        "reserve(ActorContext,QuotaRequest)",
                        "reserve(ActorContext,QuotaRequest,String)",
                        "renew(ActorContext,String)",
                        "reservationRenewalIntervalMillis()",
                        "settle(ActorContext,long,QuotaUsage)",
                        "settle(ActorContext,String,QuotaUsage)",
                        "release(ActorContext,long)",
                        "release(ActorContext,String)"),
                abstractMethods);
    }

    @Test
    void aMinimalImplementationMustImplementEveryMethodExplicitly() {
        // 该桩类必须实现全部抽象方法才能编译通过；如果接口未来又加回默认方法，
        // 本测试仍能编译，但上一个反射测试会失败。
        QuotaGovernance stub =
                new QuotaGovernance() {
                    @Override
                    public QuotaDecision reserve(ActorContext actor, QuotaRequest request) {
                        return new QuotaDecision(true, null, 1L);
                    }

                    @Override
                    public QuotaDecision reserve(
                            ActorContext actor, QuotaRequest request, String referenceKey) {
                        return new QuotaDecision(true, null, 2L);
                    }

                    @Override
                    public boolean renew(ActorContext actor, String referenceKey) {
                        return true;
                    }

                    @Override
                    public long reservationRenewalIntervalMillis() {
                        return 10_000L;
                    }

                    @Override
                    public void settle(ActorContext actor, long reservationId, QuotaUsage usage) {}

                    @Override
                    public void settle(ActorContext actor, String referenceKey, QuotaUsage usage) {}

                    @Override
                    public void release(ActorContext actor, long reservationId) {}

                    @Override
                    public void release(ActorContext actor, String referenceKey) {}
                };
        assertTrue(stub.reserve(null, new QuotaRequest(1, 0)).allowed());
        assertEquals(2L, stub.reserve(null, new QuotaRequest(1, 0), "ref").reservationId());
        assertTrue(stub.renew(null, "ref"));
        assertEquals(10_000L, stub.reservationRenewalIntervalMillis());
    }

    private static String signature(Method method) {
        String params =
                Arrays.stream(method.getParameterTypes())
                        .map(Class::getSimpleName)
                        .collect(Collectors.joining(","));
        return method.getName() + "(" + params + ")";
    }
}
