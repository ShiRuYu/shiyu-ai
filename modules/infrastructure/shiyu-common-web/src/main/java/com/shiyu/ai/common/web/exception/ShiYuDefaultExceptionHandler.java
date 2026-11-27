package com.shiyu.ai.common.web.exception;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.enums.BizResultCode;
import com.shiyu.ai.common.foundation.exception.BaseBizException;
import com.shiyu.ai.common.foundation.exception.base.BaseException;

import jakarta.validation.ConstraintViolationException;

import lombok.extern.slf4j.Slf4j;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 处理 Shi Yu Default Exception 相关事件或请求，并推进后续业务流程。
 *
 * <p>异常处理优先级（数字越小越先响应）：{@code MybatisExceptionHandler}
 *（{@link Ordered#HIGHEST_PRECEDENCE}，只处理数据库专属异常）先于本处理器，
 * 本处理器先于未声明顺序的 {@code ApiExceptionHandler}。本处理器与
 * {@code ApiExceptionHandler} 重叠的三种异常（{@link IllegalArgumentException}、
 * {@link IllegalStateException}、{@link org.springframework.web.server.ResponseStatusException}）
 * 一律由本处理器响应，不再靠 Spring 扫描顺序决定；本处理器的行为是正确的一方——
 * 固定状态码加原始异常信息，而非按异常消息子串猜测状态码。
 *
 * <p>注意：{@code SaTokenExceptionHandler} 目前同样未声明顺序，完整定序还需在
 * shiyu-ai-web 中给它 {@code HIGHEST_PRECEDENCE + 1}、给 {@code ApiExceptionHandler}
 * 显式最低优先级；在此之前，Sa-Token 的未登录异常主要由 {@code SaServletFilter#setError}
 * 在过滤器层直接处理，不经过此处。
 */
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
@RestControllerAdvice
@Slf4j
public class ShiYuDefaultExceptionHandler {

    /** SSE 客户端断开后响应已不可用，无法继续写入错误信息。 */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void clientDisconnected(AsyncRequestNotUsableException e) {
        log.debug("客户端已断开流式响应: errorType={}", e.getClass().getSimpleName());
    }

    /**
     * 执行 Shi Yu Default Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(BindException.class)
    public Result<String> exception(BindException e, BindingResult bindingResult) {
        log.warn(
                "请求参数绑定失败: errorType={}, errorMessageLength={}",
                e.getClass().getSimpleName(),
                messageLength(e));
        return Result.fail(BizResultCode.ERR_10006, getBindingResult(e, bindingResult));
    }

    private String getBindingResult(BindException e, BindingResult bindingResult) {
        if (bindingResult.getFieldErrors() != null && !bindingResult.getFieldErrors().isEmpty()) {
            StringBuilder stringBuilder = new StringBuilder();
            for (FieldError fieldError : bindingResult.getFieldErrors()) {
                stringBuilder
                        .append(fieldError.getField())
                        .append(":")
                        .append(fieldError.getDefaultMessage())
                        .append("; ");
            }
            return stringBuilder.toString();
        }
        return e.getMessage();
    }

    /**
     * 执行 Shi Yu Default Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public Result<String> exception(ConstraintViolationException e) {
        log.warn(
                "请求参数校验失败: errorType={}, errorMessageLength={}",
                e.getClass().getSimpleName(),
                messageLength(e));
        return Result.fail(BizResultCode.ERR_10007, "请求参数校验失败");
    }

    /**
     * 执行 Shi Yu Default Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public Result<String> exception(HttpMessageNotReadableException e) {
        log.warn(
                "请求体格式不正确: errorType={}, errorMessageLength={}",
                e.getClass().getSimpleName(),
                messageLength(e));
        return Result.fail(BizResultCode.BAD_REQUEST, "请求体格式不正确");
   }

   /**
    * 执行 Shi Yu Default Exception 相关业务操作，并维护必要的状态和协作关系。
    *
    * @param class 用于完成本次业务处理的 class 参数。
    * @param class 用于完成本次业务处理的 class 参数。
    */
   @ExceptionHandler({
       MissingServletRequestParameterException.class,
       MissingServletRequestPartException.class
   })
   public Result<String> missingRequestPart(Exception e) {
       log.warn(
                "请求参数缺失: errorType={}, errorMessageLength={}",
                e.getClass().getSimpleName(),
                messageLength(e));
        return Result.fail(BizResultCode.BAD_REQUEST, "请求参数不完整");
   }

   /**
    * 执行 Shi Yu Default Exception 相关业务操作，并维护必要的状态和协作关系。
    *
    * @param class 用于完成本次业务处理的 class 参数。
    * @param class 用于完成本次业务处理的 class 参数。
    */
   @ExceptionHandler({
       HttpMediaTypeNotSupportedException.class,
       HttpMediaTypeNotAcceptableException.class
   })
   public Result<String> unsupportedMediaType(Exception e) {
       log.warn(
                "请求内容类型不正确: errorType={}, errorMessageLength={}",
                e.getClass().getSimpleName(),
                messageLength(e));
        return Result.fail(BizResultCode.BAD_REQUEST, "请求内容类型不正确");
    }

    /**
     * 执行 Shi Yu Default Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public Result<String> exception(MethodArgumentTypeMismatchException e) {
        return Result.fail(BizResultCode.BAD_REQUEST, "请求参数格式不正确: " + e.getName());
    }

    /**
     * 执行 Shi Yu Default Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(ResponseStatusException.class)
    public Result<String> exception(ResponseStatusException e) {
        String message =
                e.getReason() == null || e.getReason().isBlank()
                        ? e.getStatusCode().toString()
                        : e.getReason();
        return Result.common(null, e.getStatusCode().value(), message, false);
    }

    /**
     * 执行 Shi Yu Default Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public Result<String> exception(NoResourceFoundException e) {
        return Result.fail(BizResultCode.NOT_FOUND, "资源不存在");
    }

    /**
     * 执行 Shi Yu Default Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(SecurityException.class)
    public Result<String> exception(SecurityException e) {
        log.warn(
                "安全拦截: errorType={}, errorMessageLength={}",
                e.getClass().getSimpleName(),
                messageLength(e));
        return Result.fail(BizResultCode.FORBIDDEN, "无权限执行该操作");
    }

    /**
     * 处理invalidargument。
     *
     * @param class class 参数。
     *
     * @return 处理结果。
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public Result<String> invalidArgument(IllegalArgumentException e) {
        return Result.common(null, 422, e.getMessage(), false);
    }

    /**
     * 处理invalid状态。
     *
     * @param class class 参数。
     *
     * @return 处理结果。
     */
    @ExceptionHandler(IllegalStateException.class)
    public Result<String> invalidState(IllegalStateException e) {
        return Result.common(null, 409, e.getMessage(), false);
    }

    /**
     * 执行 Shi Yu Default Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(BaseBizException.class)
    public Result<String> exception(BaseBizException e) {
        log.warn(
                "业务异常: errorType={}, errorMessageLength={}",
                e.getClass().getSimpleName(),
                messageLength(e));
        if (e.getCode() != null) {
            return Result.common(null, e.getCode(), e.getMessage(), false);
        }
        return Result.fail(BizResultCode.ERR_10009, e.getMessage());
    }

    /**
     * 执行 Shi Yu Default Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(BaseException.class)
    public Result<String> exception(BaseException e) {
        log.error(
                "已知异常: errorType={}, errorMessageLength={}",
                e.getClass().getSimpleName(),
                messageLength(e));
        return Result.fail(e.getMessage());
    }

    /**
     * 执行 Shi Yu Default Exception 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @ExceptionHandler(Exception.class)
    public Result<String> exception(Exception e) {
        log.error(
                "未处理异常: errorType={}, errorMessageLength={}",
                e.getClass().getSimpleName(),
                messageLength(e));
        return Result.fail(BizResultCode.ERROR, "服务器内部错误");
    }

    private int messageLength(Throwable exception) {
        return exception.getMessage() == null ? 0 : exception.getMessage().length();
    }
}
