package com.shiyu.ai.web.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.enums.BizResultCode;
import com.shiyu.ai.common.foundation.exception.ServiceException;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 验证 API Exception Handler 相关功能、边界条件、异常路径和协作行为。
 */
@Tag("dev")
class ApiExceptionHandlerTest {
    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void mapsValidationToHttpAndStableBusinessCodeWithoutLeakingDetails() {
        var response =
                handler.invalidArgument(
                        new IllegalArgumentException("SQL table secret does not exist"));
        Result<Void> body = response.getBody();
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, response.getStatusCode());
        assertEquals(BizResultCode.ERR_10007.getCode(), body.getCode());
        assertEquals(BizResultCode.ERR_10007.getMsg(), body.getMessage());
        assertFalse(body.isSuccess());
    }

    @Test
    void messageTextNeverChangesHttpStatus() {
        // 消息里写什么都不该改变状态：以前 "not found" 会猜成 404、"access denied" 猜成 403。
        var missingAsArgument =
                handler.invalidArgument(new IllegalArgumentException("resource not found"));
        var deniedAsState =
                handler.invalidState(new IllegalStateException("access denied for tenant"));
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, missingAsArgument.getStatusCode());
        assertEquals(BizResultCode.ERR_10007.getCode(), missingAsArgument.getBody().getCode());
        assertEquals(HttpStatus.CONFLICT, deniedAsState.getStatusCode());
        assertEquals(BizResultCode.ERR_10008.getCode(), deniedAsState.getBody().getCode());
    }

    @Test
    void mapsExplicitBusinessCodeToHttpStatus() {
        var missing = handler.unexpected(new ServiceException("资源不存在", 404));
        var forbidden = handler.unexpected(new ServiceException("无权访问", 403));
        assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
        assertEquals(BizResultCode.NOT_FOUND.getCode(), missing.getBody().getCode());
        assertEquals(HttpStatus.FORBIDDEN, forbidden.getStatusCode());
        assertEquals(BizResultCode.FORBIDDEN.getCode(), forbidden.getBody().getCode());
    }

    @Test
    void ignoresNonHttpBusinessCodes() {
        // 2001 是业务码、不是 HTTP 状态码，不参与映射，走异常类型的默认状态 500。
        var response = handler.unexpected(new ServiceException("知识点不存在", 2001));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals(BizResultCode.ERROR.getCode(), response.getBody().getCode());
        assertEquals(BizResultCode.ERROR.getMsg(), response.getBody().getMessage());
    }

    @Test
    void hidesUnexpectedRuntimeDetails() {
        var response = handler.unexpected(new RuntimeException("jdbc password=secret"));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals(BizResultCode.ERROR.getCode(), response.getBody().getCode());
        assertEquals(BizResultCode.ERROR.getMsg(), response.getBody().getMessage());
    }

    @Test
    void preservesExplicitResponseStatusExceptions() {
        var response =
                handler.responseStatus(
                        new ResponseStatusException(
                                HttpStatus.CONFLICT, "generation was modified"));
        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals(BizResultCode.ERR_10008.getCode(), response.getBody().getCode());
    }
}
