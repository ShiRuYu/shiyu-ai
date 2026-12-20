package com.shiyu.ai.common.web.servlet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * 验证 ServletUtils.isAjaxRequest 的各条判断分支，尤其是 URI 后缀匹配。
 */
class ServletUtilsTest {

    @Test
    void uriSuffixJsonOrXmlIsAjax() {
        MockHttpServletRequest json = new MockHttpServletRequest();
        json.setRequestURI("/api/users.json");
        assertTrue(ServletUtils.isAjaxRequest(json));

        MockHttpServletRequest xml = new MockHttpServletRequest();
        xml.setRequestURI("/api/users.XML");
        assertTrue(ServletUtils.isAjaxRequest(xml));
    }

    @Test
    void uriWithoutAjaxSuffixIsNotAjax() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/users");
        assertFalse(ServletUtils.isAjaxRequest(request));

        // 后缀出现在路径中间不算命中。
        MockHttpServletRequest nested = new MockHttpServletRequest();
        nested.setRequestURI("/api/users.json/detail");
        assertFalse(ServletUtils.isAjaxRequest(nested));
    }

    @Test
    void headerAndParameterSignalsAreAjax() {
        MockHttpServletRequest accept = new MockHttpServletRequest();
        accept.setRequestURI("/api/users");
        accept.addHeader("accept", MediaType.APPLICATION_JSON_VALUE);
        assertTrue(ServletUtils.isAjaxRequest(accept));

        MockHttpServletRequest xhr = new MockHttpServletRequest();
        xhr.setRequestURI("/api/users");
        xhr.addHeader("X-Requested-With", "XMLHttpRequest");
        assertTrue(ServletUtils.isAjaxRequest(xhr));

        MockHttpServletRequest param = new MockHttpServletRequest();
        param.setRequestURI("/api/users");
        param.addParameter("__ajax", "json");
        assertTrue(ServletUtils.isAjaxRequest(param));
    }
}
