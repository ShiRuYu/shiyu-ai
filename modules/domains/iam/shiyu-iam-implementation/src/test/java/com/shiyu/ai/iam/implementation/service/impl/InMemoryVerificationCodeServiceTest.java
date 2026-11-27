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
}
