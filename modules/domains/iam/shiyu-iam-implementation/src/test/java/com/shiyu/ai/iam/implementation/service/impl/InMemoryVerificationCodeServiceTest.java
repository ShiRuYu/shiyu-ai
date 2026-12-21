package com.shiyu.ai.iam.implementation.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shiyu.ai.iam.implementation.service.VerificationCodeChannel;
import com.shiyu.ai.iam.implementation.service.VerificationCodeSender;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证邮箱 / 短信验证码服务的签发、校验与 fail-closed 行为。
 */
class InMemoryVerificationCodeServiceTest {

    private InMemoryVerificationCodeService service;

    @AfterEach
    void tearDown() {
        if (service != null) {
            service.destroy();
        }
    }

    // ObjectProvider 在 Spring 7 里不是函数式接口，不能用 lambda 构造；
    // 服务只用 getIfAvailable()，用 Mockito 桩这一个方法就够了。
    @SuppressWarnings("unchecked")
    private InMemoryVerificationCodeService serviceWith(VerificationCodeSender sender) {
        ObjectProvider<VerificationCodeSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);
        return new InMemoryVerificationCodeService(provider);
    }

    @Test
    void refusesToIssueCodeWhenNoSenderIsConfigured() {
        // 没有接通任何邮件 / 短信投递器：直接拒绝，绝不签发无人能收到的码。
        service = serviceWith(null);
        assertThrows(
                IllegalStateException.class,
                () -> service.sendCode(VerificationCodeChannel.EMAIL, "a@b.test"));
        assertFalse(service.verifyCode(VerificationCodeChannel.EMAIL, "a@b.test", "123456"));
    }

    @Test
    void issuedCodeVerifiesOnceAndOnlyOnce() {
        AtomicReference<String> issued = new AtomicReference<>();
        VerificationCodeSender sender =
                (channel, recipient, code) -> issued.set(code);
        service = serviceWith(sender);

        service.sendCode(VerificationCodeChannel.EMAIL, "a@b.test");
        String code = issued.get();
        assertTrue(code != null && code.matches("\\d{6}"));
        assertTrue(service.verifyCode(VerificationCodeChannel.EMAIL, "a@b.test", code));
        // 一次有效：同一个码不能用两次。
        assertFalse(service.verifyCode(VerificationCodeChannel.EMAIL, "a@b.test", code));
    }

    @Test
    void wrongCodeFailsAndRepeatedFailuresVoidTheCode() {
        AtomicReference<String> issued = new AtomicReference<>();
        VerificationCodeSender sender =
                (channel, recipient, code) -> issued.set(code);
        service = serviceWith(sender);

        service.sendCode(VerificationCodeChannel.SMS, "13800000000");
        assertFalse(service.verifyCode(VerificationCodeChannel.SMS, "13800000000", "000000"));
        assertFalse(service.verifyCode(VerificationCodeChannel.SMS, "13800000000", "000000"));
        assertFalse(service.verifyCode(VerificationCodeChannel.SMS, "13800000000", "000000"));
        assertFalse(service.verifyCode(VerificationCodeChannel.SMS, "13800000000", "000000"));
        assertFalse(service.verifyCode(VerificationCodeChannel.SMS, "13800000000", "000000"));
        // 5 次试错后码作废，即使随后提交正确码也不再通过。
        assertFalse(service.verifyCode(VerificationCodeChannel.SMS, "13800000000", issued.get()));
    }

    @Test
    void codesAreScopedByChannelAndRecipient() {
        AtomicReference<String> issued = new AtomicReference<>();
        VerificationCodeSender sender =
                (channel, recipient, code) -> issued.set(code);
        service = serviceWith(sender);

        service.sendCode(VerificationCodeChannel.EMAIL, "a@b.test");
        String code = issued.get();
        // 邮箱码不能用来通过短信校验，别的收件人也不能用。
        assertFalse(service.verifyCode(VerificationCodeChannel.SMS, "a@b.test", code));
        assertFalse(service.verifyCode(VerificationCodeChannel.EMAIL, "other@b.test", code));
        assertEquals(6, code.length());
    }

    @Test
    void concurrentCorrectVerificationsSucceedExactlyOnce() throws Exception {
        AtomicReference<String> issued = new AtomicReference<>();
        service = serviceWith((channel, recipient, code) -> issued.set(code));
        service.sendCode(VerificationCodeChannel.EMAIL, "a@b.test");
        String code = issued.get();

        AtomicInteger successes = new AtomicInteger();
        runConcurrently(20, () -> {
            if (service.verifyCode(VerificationCodeChannel.EMAIL, "a@b.test", code)) {
                successes.incrementAndGet();
            }
        });
        // compute 原子段内消费：20 个并发正确校验只有一个成功。
        assertEquals(1, successes.get());
    }

    @Test
    void concurrentWrongVerificationsCannotExceedAttemptCap() throws Exception {
        AtomicReference<String> issued = new AtomicReference<>();
        service = serviceWith((channel, recipient, code) -> issued.set(code));
        service.sendCode(VerificationCodeChannel.EMAIL, "a@b.test");

        runConcurrently(20, () -> assertFalse(
                service.verifyCode(VerificationCodeChannel.EMAIL, "a@b.test", "000000")));
        // 5 次上限在并发下同样生效：码已作废，正确码不再通过。
        assertFalse(service.verifyCode(VerificationCodeChannel.EMAIL, "a@b.test", issued.get()));
    }

    @Test
    void failedSendDoesNotRemoveCodeIssuedByConcurrentResend() throws Exception {
        CountDownLatch firstSendEntered = new CountDownLatch(1);
        CountDownLatch releaseFirstSend = new CountDownLatch(1);
        AtomicInteger sends = new AtomicInteger();
        AtomicReference<String> secondCode = new AtomicReference<>();
        VerificationCodeSender sender = (channel, recipient, code) -> {
            if (sends.incrementAndGet() == 1) {
                firstSendEntered.countDown();
                try {
                    if (!releaseFirstSend.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("first send was never released");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                throw new IllegalStateException("delivery failed");
            }
            secondCode.set(code);
        };
        service = serviceWith(sender);

        AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        Thread first = new Thread(() -> {
            try {
                service.sendCode(VerificationCodeChannel.EMAIL, "a@b.test");
            } catch (Throwable e) {
                firstFailure.set(e);
            }
        });
        first.start();
        assertTrue(firstSendEntered.await(5, TimeUnit.SECONDS));
        // 第一封投递未完成时重发：新码替换旧码并投递成功。
        service.sendCode(VerificationCodeChannel.EMAIL, "a@b.test");
        releaseFirstSend.countDown();
        first.join(5_000);

        assertTrue(firstFailure.get() instanceof IllegalStateException);
        // 先失败者的条件删除只删自己那条，后发者的码仍然有效。
        assertTrue(service.verifyCode(VerificationCodeChannel.EMAIL, "a@b.test", secondCode.get()));
    }

    private static void runConcurrently(int threads, Runnable task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(threads)) {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    task.run();
                    return null;
                }));
            }
            start.countDown();
            for (var future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        }
    }
}
