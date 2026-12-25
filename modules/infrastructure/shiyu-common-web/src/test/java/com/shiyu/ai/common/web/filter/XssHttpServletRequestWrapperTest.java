package com.shiyu.ai.common.web.filter;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.servlet.ServletInputStream;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Map;

/**
 * 验证 XssHttpServletRequestWrapper 各读入口的 XSS 过滤覆盖面，
 * 以及 JSON 请求体的上限、缓存重读与字符集处理。
 */
class XssHttpServletRequestWrapperTest {

    private XssHttpServletRequestWrapper wrapped(MockHttpServletRequest request) {
        return new XssHttpServletRequestWrapper(request);
    }

    @Test
    void getParameterIsFiltered() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addParameter("q", "<script>alert(1)</script>hello");
        request.addParameter("name", "  padded  ");

        XssHttpServletRequestWrapper wrapper = wrapped(request);

        assertEquals("alert(1)hello", wrapper.getParameter("q"));
        assertEquals("padded", wrapper.getParameter("name"));
        assertNull(wrapper.getParameter("missing"));
    }

    @Test
    void getParameterValuesAreFiltered() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addParameter("tag", "<b>bold</b>", "  plain  ");

        assertArrayEquals(
                new String[] {"bold", "plain"},
                wrapped(request).getParameterValues("tag"));
        assertNull(wrapped(request).getParameterValues("missing"));
    }

    @Test
    void getParameterMapIsFiltered() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addParameter("q", "<img src=x onerror=alert(1)>");

        Map<String, String[]> map = wrapped(request).getParameterMap();

        assertArrayEquals(new String[] {""}, map.get("q"));
        // 原始请求不受影响
        assertEquals("<img src=x onerror=alert(1)>", request.getParameter("q"));
    }

    @Test
    void headersAreFiltered() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Custom", "<script>evil</script>");
        request.addHeader("X-Multi", "<b>one</b>");
        request.addHeader("X-Multi", "  two  ");

        XssHttpServletRequestWrapper wrapper = wrapped(request);

        assertEquals("evil", wrapper.getHeader("X-Custom"));
        Enumeration<String> values = wrapper.getHeaders("X-Multi");
        assertEquals("one", values.nextElement());
        assertEquals("two", values.nextElement());
        assertTrue(Collections.list(wrapper.getHeaders("X-Missing")).isEmpty());
        assertNull(wrapper.getHeader("X-Missing"));
    }

    @Test
    void jsonBodyIsFiltered() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent("{\"name\":\"<script>alert(1)</script>\"}".getBytes(StandardCharsets.UTF_8));

        String body =
                new String(
                        wrapped(request).getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        assertEquals("{\"name\":\"alert(1)\"}", body);
    }

    @Test
    void jsonStreamReportsRemainingAndFinished() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent("{\"name\":\"x\"}".getBytes(StandardCharsets.UTF_8));

        ServletInputStream stream = wrapped(request).getInputStream();

        assertTrue(stream.isReady());
        assertFalse(stream.isFinished());
        assertEquals(12, stream.available());

        assertEquals('{', stream.read());
        assertEquals(11, stream.available());
        assertFalse(stream.isFinished());

        stream.readAllBytes();
        assertEquals(0, stream.available());
        assertTrue(stream.isFinished());
        assertTrue(stream.isReady());
    }

    @Test
    void nonJsonBodyPassesThrough() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setContentType(MediaType.TEXT_PLAIN_VALUE);
        request.setContent("<b>raw</b>".getBytes(StandardCharsets.UTF_8));

        String body =
                new String(wrapped(request).getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        assertEquals("<b>raw</b>", body);
    }

    private MockHttpServletRequest jsonRequest(byte[] content) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent(content);
        return request;
    }

    @Test
    void jsonBodyCanBeReadRepeatedlyAndEmptyBodyIsEmptyStream() throws Exception {
        XssHttpServletRequestWrapper wrapper =
                wrapped(jsonRequest("{\"name\":\"<b>x</b>\"}".getBytes(StandardCharsets.UTF_8)));

        assertEquals(
                "{\"name\":\"x\"}",
                new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        assertEquals(
                "{\"name\":\"x\"}",
                new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8));

        ServletInputStream empty = wrapped(jsonRequest(new byte[0])).getInputStream();
        assertEquals(0, empty.available());
        assertTrue(empty.isFinished());
    }

    @Test
    void readerReturnsFilteredJsonBody() throws Exception {
        MockHttpServletRequest request =
                jsonRequest(
                        "{\"name\":\"<script>alert(1)</script>\"}"
                                .getBytes(StandardCharsets.UTF_8));
        request.setCharacterEncoding(StandardCharsets.UTF_8.name());

        assertEquals("{\"name\":\"alert(1)\"}", wrapped(request).getReader().readLine());
    }

    @Test
    void jsonBodyUsesRequestEncoding() throws Exception {
        Charset gbk = Charset.forName("GBK");
        MockHttpServletRequest request =
                jsonRequest("{\"name\":\"<b>中文</b>\"}".getBytes(gbk));
        request.setCharacterEncoding("GBK");

        String body = new String(wrapped(request).getInputStream().readAllBytes(), gbk);

        assertEquals("{\"name\":\"中文\"}", body);
    }

    @Test
    void oversizedJsonBodyIsRejectedAndFailureIsCached() {
        XssHttpServletRequestWrapper wrapper =
                new XssHttpServletRequestWrapper(
                        jsonRequest("{\"name\":\"too-long\"}".getBytes(StandardCharsets.UTF_8)), 4);

        RequestBodyTooLargeException exception =
                assertThrows(RequestBodyTooLargeException.class, wrapper::getInputStream);
        assertEquals(4, exception.getMaxBodyBytes());
        // 原流已被消费，重试仍抛超限而不是静默返回空体。
        assertThrows(RequestBodyTooLargeException.class, wrapper::getInputStream);
    }
}
