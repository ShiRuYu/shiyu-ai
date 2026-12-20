package com.shiyu.ai.common.web.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.servlet.ServletInputStream;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

/**
 * 验证 RepeatedlyRequestWrapper 可重复读，且流的 available/isFinished/isReady 符合 Servlet 语义。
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
}
