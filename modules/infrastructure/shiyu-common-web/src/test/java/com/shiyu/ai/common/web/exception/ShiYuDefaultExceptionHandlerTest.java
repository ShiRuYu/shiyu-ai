package com.shiyu.ai.common.web.exception;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.enums.BizResultCode;
import com.shiyu.ai.common.foundation.exception.base.BaseException;
import com.shiyu.ai.common.web.filter.RequestBodyTooLargeException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

/**
 * 验证 ShiYuDefaultExceptionHandler 对重叠异常的响应唯一确定，且 HTTP 状态按错误类型真实返回、领域异常保留稳定 code。
 *
 * <p>用按消息子串猜状态码、但不声明顺序的桩 advice 模拟竞争处理器：即使桩先注册，
 * 带 {@code @Order} 的 ShiYuDefaultExceptionHandler 也必须赢。
 */
class ShiYuDefaultExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        // 故意把桩 advice 放在前面：若 @Order 不起作用，测试会失败。
        mockMvc =
                MockMvcBuilders.standaloneSetup(new ThrowingController())
                        .setControllerAdvice(
                                new CompetingExceptionHandler(),
                                new ShiYuDefaultExceptionHandler())
                        .setMessageConverters(new JacksonJsonHttpMessageConverter())
                        .build();
    }

    @Test
    void illegalArgumentUsesFixedStatusInsteadOfMessageSniffing() throws Exception {
        mockMvc.perform(get("/iae").param("message", "user not found"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value(422))
                .andExpect(jsonPath("$.message").value("user not found"))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void illegalStateUsesFixedStatusInsteadOfMessageSniffing() throws Exception {
        mockMvc.perform(get("/ise").param("message", "record not found"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.message").value("record not found"))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void responseStatusKeepsReasonInsteadOfGenericCodeMessage() throws Exception {
        mockMvc.perform(get("/rse"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("custom reason"))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void runtimeExceptionFallsBackToDefaultHandler() throws Exception {
        mockMvc.perform(get("/rte"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("服务器内部错误"))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void checkedExceptionIsHandledByDefaultHandler() throws Exception {
        mockMvc.perform(get("/ex"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("服务器内部错误"))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void baseExceptionMessageIsNotExposed() throws Exception {
        mockMvc.perform(get("/base"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("服务器内部错误"));
    }

    @Test
    void responseStatus5xxReasonIsNotExposed() throws Exception {
        mockMvc.perform(get("/rse5xx"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("服务器内部错误"));
    }

    @Test
    void domainAccessDeniedMapsToForbiddenWithStableCode() throws Exception {
        mockMvc.perform(get("/domain-denied"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.error").value("AGENT_ACCESS_DENIED"))
                .andExpect(jsonPath("$.message").value("无权访问该智能体"))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void domainRejectionMapsToUnprocessableWithStableCode() throws Exception {
        mockMvc.perform(get("/domain-rejected"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value(422))
                .andExpect(jsonPath("$.error").value("QUOTA_RULE_VIOLATED"))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void serviceExceptionKeepsBusinessMappingAfterJoiningDomainTree() throws Exception {
        // BaseBizException 已挂到 DomainException 树下，但更具体的业务异常
        // 处理器必须胜出：无码业务拒绝仍是 422 + ERR_10009 + 原消息，
        // 不变成领域异常的 error 字段口径。
        mockMvc.perform(get("/service"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value(10009))
                .andExpect(jsonPath("$.message").value("业务拒绝"))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void serviceExceptionWithHttpCodeKeepsStatusAndCode() throws Exception {
        mockMvc.perform(get("/service-409"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.message").value("状态冲突"));
    }

    @Test
    void serviceExceptionWith5xxCodeDoesNotExposeMessage() throws Exception {
        mockMvc.perform(get("/service-500"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("服务器内部错误"));
    }

    @Test
    void requestBodyTooLargeMapsTo413() throws Exception {
        mockMvc.perform(get("/too-large"))
                .andExpect(status().is(413))
                .andExpect(jsonPath("$.code").value(413))
                .andExpect(jsonPath("$.message").value("请求体过大"))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void notReadableCausedByTooLargeMapsTo413Not400() throws Exception {
        mockMvc.perform(get("/not-readable-too-large"))
                .andExpect(status().is(413))
                .andExpect(jsonPath("$.code").value(413))
                .andExpect(jsonPath("$.message").value("请求体过大"))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void controlFlowSignalEscapingToHttpMapsToGeneric500() throws Exception {
        mockMvc.perform(get("/control-flow"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("服务器内部错误"));
    }

    @RestController
    static class ThrowingController {

        @GetMapping("/domain-denied")
        public Result<Void> domainDenied() {
            throw new com.shiyu.ai.kernel.error.DomainAccessDeniedException(
                    "AGENT_ACCESS_DENIED", "无权访问该智能体");
        }

        @GetMapping("/domain-rejected")
        public Result<Void> domainRejected() {
            throw new com.shiyu.ai.kernel.error.DomainException(
                    "QUOTA_RULE_VIOLATED", "配额规则不满足");
        }


        @GetMapping("/service")
        public Result<Void> service() {
            throw new com.shiyu.ai.common.foundation.exception.ServiceException("业务拒绝");
        }

        @GetMapping("/service-409")
        public Result<Void> service409() {
            throw new com.shiyu.ai.common.foundation.exception.ServiceException("状态冲突", 409);
        }

        @GetMapping("/service-500")
        public Result<Void> service500() {
            throw new com.shiyu.ai.common.foundation.exception.ServiceException(
                    "upstream internal detail", 500);
        }

        @GetMapping("/too-large")
        public Result<Void> tooLarge() throws Exception {
            throw new RequestBodyTooLargeException(1024);
        }

        @GetMapping("/not-readable-too-large")
        public Result<Void> notReadableTooLarge() {
            throw new HttpMessageNotReadableException(
                    "Failed to read request",
                    new RequestBodyTooLargeException(1024),
                    new MockHttpInputMessage(new byte[0]));
        }

        @GetMapping("/control-flow")
        public Result<Void> controlFlow() {
            throw new com.shiyu.ai.kernel.error.ControlFlowSignalException(
                    "EXECUTION_PAUSE_REQUESTED", "execution pause requested") {};
        }

        @GetMapping("/iae")
        public Result<Void> illegalArgument(String message) {
            throw new IllegalArgumentException(message);
        }

        @GetMapping("/ise")
        public Result<Void> illegalState(String message) {
            throw new IllegalStateException(message);
        }

        @GetMapping("/rse")
        public Result<Void> responseStatus() {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "custom reason");
        }

        @GetMapping("/base")
        public Result<Void> base() {
            throw new BaseException("file", "/var/data/secret-path.db 不可写");
        }

        @GetMapping("/rse5xx")
        public Result<Void> responseStatus5xx() {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR, "jdbc:mysql://internal-host/db 连接失败");
        }

        @GetMapping("/rte")
        public Result<Void> runtime() {
            throw new RuntimeException("boom");
        }

        @GetMapping("/ex")
        public Result<Void> checked() throws Exception {
            throw new Exception("checked boom");
        }
    }

    /**
     * 竞争处理器桩：按异常消息子串猜测 HTTP 状态，且不声明顺序。
     */
    @org.springframework.web.bind.annotation.RestControllerAdvice
    static class CompetingExceptionHandler {

        @org.springframework.web.bind.annotation.ExceptionHandler(
                IllegalArgumentException.class)
        public ResponseEntity<Result<Void>> invalidArgument(IllegalArgumentException error) {
            String normalized = String.valueOf(error.getMessage()).toLowerCase(Locale.ROOT);
            HttpStatus status =
                    normalized.contains("not found")
                            ? HttpStatus.NOT_FOUND
                            : normalized.contains("access denied")
                                            || normalized.contains("forbidden")
                                    ? HttpStatus.FORBIDDEN
                                    : normalized.contains("already")
                                                    || normalized.contains("conflict")
                                                    || normalized.contains("modified")
                                            ? HttpStatus.CONFLICT
                                            : HttpStatus.UNPROCESSABLE_CONTENT;
            return failure(status);
        }

        @org.springframework.web.bind.annotation.ExceptionHandler(IllegalStateException.class)
        public ResponseEntity<Result<Void>> invalidState(IllegalStateException error) {
            HttpStatus status =
                    String.valueOf(error.getMessage())
                                    .toLowerCase(Locale.ROOT)
                                    .contains("not found")
                            ? HttpStatus.NOT_FOUND
                            : HttpStatus.CONFLICT;
            return failure(status);
        }

        @org.springframework.web.bind.annotation.ExceptionHandler(RuntimeException.class)
        public ResponseEntity<Result<Void>> unexpected(RuntimeException error) {
            return failure(HttpStatus.INTERNAL_SERVER_ERROR);
        }

        @org.springframework.web.bind.annotation.ExceptionHandler(ResponseStatusException.class)
        public ResponseEntity<Result<Void>> responseStatus(ResponseStatusException error) {
            HttpStatus status = HttpStatus.valueOf(error.getStatusCode().value());
            return failure(status);
        }

        private ResponseEntity<Result<Void>> failure(HttpStatus status) {
            BizResultCode code =
                    switch (status) {
                        case NOT_FOUND -> BizResultCode.NOT_FOUND;
                        case FORBIDDEN -> BizResultCode.FORBIDDEN;
                        case UNPROCESSABLE_CONTENT -> BizResultCode.ERR_10007;
                        case CONFLICT -> BizResultCode.ERR_10008;
                        default -> BizResultCode.ERROR;
                    };
            return ResponseEntity.status(status)
                    .body(Result.common(null, code.getCode(), code.getMsg(), false));
        }
    }
}
