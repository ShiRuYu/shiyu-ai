package com.shiyu.ai.common.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.shiyu.ai.common.storage.api.DistributedLeaseStore;
import com.shiyu.ai.common.storage.idempotency.LocalIdempotencyStore;
import com.shiyu.ai.common.storage.lease.LocalLeaseStore;

import org.junit.jupiter.api.Test;

import java.time.Duration;

/**
 * 验证本地幂等存储过期与重复键拒绝、分布式租约便捷方法复用既有租约契约，以及过期租约不能续租复活。
 */
class IdempotencyAndLeaseStoreTest {

    @Test
    void localIdempotencyExpiresAndRejectsDuplicateKeys() throws Exception {
        LocalIdempotencyStore store = new LocalIdempotencyStore();
        Duration ttl = Duration.ofSeconds(1);

        assertThat(store.putIfAbsent("request-1", ttl)).isTrue();
        assertThat(store.putIfAbsent("request-1", Duration.ofSeconds(1))).isFalse();
        assertThat(store.contains("request-1")).isTrue();

        long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        boolean expired = false;
        while (System.nanoTime() < deadline) {
            if (!store.contains("request-1")) {
                expired = true;
                break;
            }
            Thread.sleep(10);
        }
        assertThat(expired).isTrue();
    }

    @Test
    void distributedLeaseConvenienceMethodsUseTheExistingLeaseContract() {
        DistributedLeaseStore store = new LocalLeaseStore();

        assertThat(store.acquire("resource", Duration.ofSeconds(1))).isTrue();
        assertThat(store.renew("resource", Duration.ofSeconds(1))).isTrue();
        store.release("resource");
        assertThat(store.acquire("resource", Duration.ofSeconds(1))).isTrue();
    }

    @Test
    void expiredLeaseCannotBeRenewed() throws Exception {
        LocalLeaseStore store = new LocalLeaseStore();

        assertThat(store.tryAcquire("job", "owner-a", Duration.ofMillis(100))).isTrue();
        Thread.sleep(300);

        assertThat(store.renew("job", "owner-a", Duration.ofSeconds(1))).isFalse();
        // 过期记录已清除，他人可立即接管。
        assertThat(store.tryAcquire("job", "owner-b", Duration.ofSeconds(1))).isTrue();
        assertThat(store.renew("job", "owner-a", Duration.ofSeconds(1))).isFalse();
    }

    @Test
    void renewBeforeExpiryExtendsLease() throws Exception {
        LocalLeaseStore store = new LocalLeaseStore();

        assertThat(store.tryAcquire("job", "owner-a", Duration.ofMillis(300))).isTrue();
        Thread.sleep(100);
        assertThat(store.renew("job", "owner-a", Duration.ofMillis(600))).isTrue();
        Thread.sleep(300);

        // 已超过原始过期点，但仍在续租后的有效期内。
        assertThat(store.tryAcquire("job", "owner-b", Duration.ofSeconds(1))).isFalse();
        assertThat(store.renew("job", "owner-a", Duration.ofSeconds(1))).isTrue();
    }

    @Test
    void sameOwnerReacquireExtendsLeaseAndInvalidArgumentsFail() throws Exception {
        LocalLeaseStore store = new LocalLeaseStore();

        assertThat(store.tryAcquire("job", "owner-a", Duration.ofMillis(300))).isTrue();
        Thread.sleep(100);
        assertThat(store.tryAcquire("job", "owner-a", Duration.ofMillis(600))).isTrue();
        Thread.sleep(300);
        assertThat(store.tryAcquire("job", "owner-b", Duration.ofSeconds(1))).isFalse();

        assertThat(store.tryAcquire(null, "owner-a", Duration.ofSeconds(1))).isFalse();
        assertThat(store.tryAcquire("job", " ", Duration.ofSeconds(1))).isFalse();
        assertThat(store.renew("job", "owner-a", Duration.ZERO)).isFalse();
        assertThat(store.renew("missing", "owner-a", Duration.ofSeconds(1))).isFalse();
    }
}
