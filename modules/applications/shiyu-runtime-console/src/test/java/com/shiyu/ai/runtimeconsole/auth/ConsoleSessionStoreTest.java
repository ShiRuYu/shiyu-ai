package com.shiyu.ai.runtimeconsole.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

/** 覆盖可重复兑换的授权凭据和浏览器会话的生命周期行为。 */
class ConsoleSessionStoreTest {

    @Test
    void exchangesGrantForIndependentSessionAndCsrfSecrets() {
        ConsoleSessionStore store = new ConsoleSessionStore(Clock.systemUTC());

        String code = store.issueGrant();
        ConsoleSessionStore.Session session = store.exchange(code);

        assertNotNull(session);
        assertNotEquals(code, session.sessionId());
        assertNotEquals(session.sessionId(), session.csrfToken());
        assertEquals(session, store.findSession(session.sessionId()));
        ConsoleSessionStore.Session second = store.exchange(code);
        assertNotNull(second, "the browser grant must be reusable within its lifetime");
        assertNotEquals(session.sessionId(), second.sessionId());
    }

    @Test
    void rejectsExpiredOrUnknownGrant() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        ConsoleSessionStore store = new ConsoleSessionStore(clock);
        String code = store.issueGrant();

        clock.advance(Duration.ofHours(8));

        assertNull(store.exchange(code));
        assertNull(store.exchange("not-a-valid-code"));
        assertNull(store.findSession("anything"));
    }

    @Test
    void revokeRemovesTheInMemoryBrowserSession() {
        ConsoleSessionStore store = new ConsoleSessionStore(Clock.systemUTC());
        ConsoleSessionStore.Session session = store.exchange(store.issueGrant());

        assertTrue(store.revoke(session.sessionId()));
        assertFalse(store.revoke(session.sessionId()));
        assertNull(store.findSession(session.sessionId()));
    }

    @Test
    void sessionExpiresAfterDefaultLifetimeAndIsRemoved() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        ConsoleSessionStore store = new ConsoleSessionStore(clock);
        ConsoleSessionStore.Session session = store.exchange(store.issueGrant());

        clock.advance(Duration.ofHours(8).minusSeconds(1));
        assertNotNull(store.findSession(session.sessionId()), "session must be valid before its lifetime ends");

        clock.advance(Duration.ofSeconds(1));
        assertNull(store.findSession(session.sessionId()), "session must be rejected once expired");
        assertFalse(store.revoke(session.sessionId()), "expired session must already be removed");
        assertNull(store.findSession(session.sessionId()));
    }

    @Test
    void customSessionLifetimeIsHonoured() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        ConsoleSessionStore store = new ConsoleSessionStore(clock, Duration.ofMinutes(30));
        ConsoleSessionStore.Session session = store.exchange(store.issueGrant());

        clock.advance(Duration.ofMinutes(29));
        assertNotNull(store.findSession(session.sessionId()));

        clock.advance(Duration.ofMinutes(1));
        assertNull(store.findSession(session.sessionId()));
    }

    /** 为会话生命周期测试提供可控的时间源。 */
    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> instant;

        private MutableClock(Instant instant) {
            this.instant = new AtomicReference<>(instant);
        }

        private void advance(Duration duration) {
            instant.updateAndGet(value -> value.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant.get();
        }
    }
}
