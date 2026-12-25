package com.shiyu.ai.common.web.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.servlet.ServletInputStream;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * 验证 RepeatedlyRequestWrapper 可重复读、流的 available/isFinished/isReady 符合 Servlet 语义，
 * 且请求体上限与 getReader 字符集（请求 encoding 或 UTF-8）生效。
 */
class RepeatedlyRequestWrapperTest {

    private RepeatedlyRequestWrapper wrapped(String body) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return new RepeatedlyRequestWrapper(request, new MockHttpServletResponse());
    }

    @Test
    void streamReportsRemainingAndFinished() throws Exception {
        ServletInputStream stream = wrapped("hello").getInputStream();

        assertTrue(stream.isReady());
        assertFalse(stream.isFinished());
        assertEquals(5, stream.available());

        assertEquals('h', stream.read());
        assertEquals(4, stream.available());
        assertFalse(stream.isFinished());

        assertEquals("ello", new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        assertEquals(0, stream.available());
        assertTrue(stream.isFinished());
        assertTrue(stream.isReady());
        assertEquals(-1, stream.read());
    }

    @Test
    void emptyBodyIsFinishedImmediately() throws Exception {
        ServletInputStream stream = wrapped("").getInputStream();

        assertEquals(0, stream.available());
        assertTrue(stream.isFinished());
        assertTrue(stream.isReady());
    }

    @Test
    void bodyCanBeReadRepeatedly() throws Exception {
        RepeatedlyRequestWrapper wrapper = wrapped("hello");

        assertEquals(
                "hello",
                new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        assertEquals(
                "hello",
                new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        assertEquals("hello", wrapper.getReader().readLine());
    }

    @Test
    void bodyAtLimitIsAcceptedAndOverLimitIsRejected() throws Exception {
        MockHttpServletRequest atLimit = new MockHttpServletRequest();
        atLimit.setContent("12345".getBytes(StandardCharsets.UTF_8));
        RepeatedlyRequestWrapper wrapper =
                new RepeatedlyRequestWrapper(atLimit, new MockHttpServletResponse(), 5);
        assertEquals(
                "12345",
                new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8));

        MockHttpServletRequest overLimit = new MockHttpServletRequest();
        overLimit.setContent("123456".getBytes(StandardCharsets.UTF_8));
        RequestBodyTooLargeException exception =
                assertThrows(
                        RequestBodyTooLargeException.class,
                        () ->
                                new RepeatedlyRequestWrapper(
                                        overLimit, new MockHttpServletResponse(), 5));
        assertEquals(5, exception.getMaxBodyBytes());
    }

    @Test
    void readerUsesRequestEncoding() throws Exception {
        Charset gbk = Charset.forName("GBK");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setContent("中文".getBytes(gbk));
        RepeatedlyRequestWrapper wrapper =
                new RepeatedlyRequestWrapper(request, new MockHttpServletResponse());
        // 构造时默认 UTF-8，下游改设 encoding 后 getReader 以改设为准。
        wrapper.setCharacterEncoding("GBK");

        assertEquals("中文", wrapper.getReader().readLine());
    }

    @Test
    void readerFallsBackToUtf8ForUnsupportedEncoding() throws Exception {
        RepeatedlyRequestWrapper wrapper = wrapped("中文");
        wrapper.setCharacterEncoding("not-a-charset");

        assertEquals("中文", wrapper.getReader().readLine());
    }
}
