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
        Result<String> result = handler.exception(new ServiceException("resource does not exist"));

        assertEquals(BizResultCode.ERR_10009.getCode(), result.getCode());
        assertEquals("resource does not exist", result.getMessage());
        assertFalse(result.isSuccess());
    }

    @Test
    void preservesExplicitBusinessCodes() {
        Result<String> result = handler.exception(new ServiceException("relation invalid", 2001));

        assertEquals(2001, result.getCode());
        assertEquals("relation invalid", result.getMessage());
        assertFalse(result.isSuccess());
    }

    @Test
    void mapsResponseStatusExceptionsWithoutTurningThemIntoInternalErrors() {
        Result<String> result =
                handler.exception(
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "resource absent"));

        assertEquals(HttpStatus.NOT_FOUND.value(), result.getCode());
        assertEquals("resource absent", result.getMessage());
        assertFalse(result.isSuccess());
    }

    @Test
    void mapsValidationAndStateConflictsToStableHttpCodes() {
        assertEquals(
                422,
                handler.invalidArgument(new IllegalArgumentException("invalid input")).getCode());
        assertEquals(
                409, handler.invalidState(new IllegalStateException("version conflict")).getCode());
    }

    @Test
    void hidesSecurityExceptionDetailsFromClients() {
        Result<String> result = handler.exception(new SecurityException("internal policy detail"));

        assertEquals(BizResultCode.FORBIDDEN.getCode(), result.getCode());
        assertEquals("无权限执行该操作", result.getMessage());
        assertFalse(result.getMessage().contains("internal policy detail"));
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
