package com.shiyu.ai.web.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.enums.BizResultCode;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.web.exception.ShiYuDefaultExceptionHandler;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 验证默认异常处理映射：业务异常保留显式错误码、校验/状态冲突映射稳定 HTTP 码、安全异常细节不外泄、未知失败保留内部错误。
 */
@Tag("dev")
class ShiYuDefaultExceptionHandlerTest {

    private final ShiYuDefaultExceptionHandler handler = new ShiYuDefaultExceptionHandler();

    @Test
    void mapsUncodedBusinessExceptionsToBusinessFailure() {
        var response = handler.exception(new ServiceException("resource does not exist"));
        Result<String> result = response.getBody();
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, response.getStatusCode());

        assertEquals(BizResultCode.ERR_10009.getCode(), result.getCode());
        assertEquals("resource does not exist", result.getMessage());
        assertFalse(result.isSuccess());
    }

    @Test
    void preservesExplicitBusinessCodes() {
        var response = handler.exception(new ServiceException("relation invalid", 2001));
        Result<String> result = response.getBody();
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, response.getStatusCode());

        assertEquals(2001, result.getCode());
        assertEquals("relation invalid", result.getMessage());
        assertFalse(result.isSuccess());
    }

    @Test
    void mapsResponseStatusExceptionsWithoutTurningThemIntoInternalErrors() {
        var response =
                handler.exception(
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "resource absent"));
        Result<String> result = response.getBody();
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());

        assertEquals(HttpStatus.NOT_FOUND.value(), result.getCode());
        assertEquals("resource absent", result.getMessage());
        assertFalse(result.isSuccess());
    }

    @Test
    void mapsValidationAndStateConflictsToStableHttpCodes() {
        var argument = handler.invalidArgument(new IllegalArgumentException("invalid input"));
        assertEquals(422, argument.getBody().getCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, argument.getStatusCode());
        var state = handler.invalidState(new IllegalStateException("version conflict"));
        assertEquals(409, state.getBody().getCode());
        assertEquals(HttpStatus.CONFLICT, state.getStatusCode());
    }

    @Test
    void hidesSecurityExceptionDetailsFromClients() {
        var response = handler.exception(new SecurityException("internal policy detail"));
        Result<String> result = response.getBody();
        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

        assertEquals(BizResultCode.FORBIDDEN.getCode(), result.getCode());
        assertEquals("无权限执行该操作", result.getMessage());
        assertFalse(result.getMessage().contains("internal policy detail"));
    }

    @Test
    void mapsCauseWrappedBusinessExceptionsToInternalError() {
        var response =
                handler.exception(
                        new ServiceException(
                                "登录失败，请稍后重试", new IllegalStateException("db down")));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals(BizResultCode.ERR_10009.getCode(), response.getBody().getCode());
    }

    @Test
    void mapsPermissionBusinessCodesToForbidden() {
        var response = handler.exception(new ServiceException("越权操作", 11004));

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals(11004, response.getBody().getCode());
    }

    @Test
    void mapsHandledFailureMessagesToBusinessErrors() {
        Result<Void> result = Result.fail("handled failure");

        assertEquals(BizResultCode.ERR_10009.getCode(), result.getCode());
        assertEquals("handled failure", result.getMessage());
        assertFalse(result.isSuccess());
    }

    @Test
    void retainsInternalErrorForUnspecifiedFailures() {
        Result<Void> result = Result.fail();

        assertEquals(BizResultCode.ERROR.getCode(), result.getCode());
        assertFalse(result.isSuccess());
    }
}
