package com.shiyu.ai.web.common;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.enums.BizResultCode;
import com.shiyu.ai.common.foundation.exception.BaseBizException;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * 处理 API Exception 相关事件或请求，并推进后续业务流程。
 *
 * <p>HTTP 状态只由显式映射决定：异常自身携带的状态（{@link ResponseStatusException}）、
 * 业务异常自带错误码到状态的映射表、异常类型到状态的映射表；三者都未命中时
 * 一律 500。不再从异常消息里猜状态——消息是给人阅读的，改一句文案不该改变
 * HTTP 语义。
 *
 * <p>三方处理器的相对顺序全部显式化：SaTokenExceptionHandler（HIGHEST + 1）
 * &gt; ShiYuDefaultExceptionHandler（HIGHEST + 2）&gt; 本处理器（LOWEST）；
 * 同一异常被多方接住时不再依赖扫描顺序。
 */
@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice
public class ApiExceptionHandler {

    /** 异常类型到 HTTP 状态的显式映射；不在表里的运行时异常一律 500。 */
    private static final Map<Class<? extends RuntimeException>, HttpStatus> TYPE_TO_STATUS =
            Map.of(
                    IllegalArgumentException.class, HttpStatus.UNPROCESSABLE_CONTENT,
                    IllegalStateException.class, HttpStatus.CONFLICT);

    /**
     * 业务异常自带错误码到 HTTP 状态的显式映射。
     *
     * <p>只认错误码本身就是 HTTP 状态码的情况（400/401/403/404/409/422）；业务码
     * （如 2001）不参与映射，走异常类型的默认状态。
     */
    private static final Map<Integer, HttpStatus> CODE_TO_STATUS =
            Map.of(
                    400, HttpStatus.BAD_REQUEST,
                    401, HttpStatus.UNAUTHORIZED,
                    403, HttpStatus.FORBIDDEN,
                    404, HttpStatus.NOT_FOUND,
                    409, HttpStatus.CONFLICT,
                    422, HttpStatus.UNPROCESSABLE_CONTENT);

    /**
     * 执行 API Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Result<Void>> invalidArgument(IllegalArgumentException error) {
        return failure(statusFor(error));
    }

    /**
     * 执行 API Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Result<Void>> invalidState(IllegalStateException error) {
        return failure(statusFor(error));
    }

    /**
     * 执行 API Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Result<Void>> unexpected(RuntimeException error) {
        return failure(statusFor(error));
    }

    /**
     * 执行 API Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Result<Void>> responseStatus(ResponseStatusException error) {
        return failure(statusFor(error));
    }

    /**
     * 解析顺序：异常自身携带的状态 &gt; 业务异常自带的显式错误码 &gt; 异常类型的
     * 映射表（沿继承链向上找，子类继承父类的映射） &gt; 未知异常默认 500。
     */
    private HttpStatus statusFor(RuntimeException error) {
        if (error instanceof ResponseStatusException statusError) {
            return HttpStatus.valueOf(statusError.getStatusCode().value());
        }
        if (error instanceof BaseBizException biz && biz.getCode() != null) {
            HttpStatus mapped = CODE_TO_STATUS.get(biz.getCode());
            if (mapped != null) {
                return mapped;
            }
        }
        Class<?> type = error.getClass();
        while (type != null) {
            HttpStatus mapped = TYPE_TO_STATUS.get(type);
            if (mapped != null) {
                return mapped;
            }
            type = type.getSuperclass();
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    private ResponseEntity<Result<Void>> failure(HttpStatus status) {
        BizResultCode code =
                switch (status) {
                    case BAD_REQUEST -> BizResultCode.BAD_REQUEST;
                    case UNAUTHORIZED -> BizResultCode.UNAUTHORIZED;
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
