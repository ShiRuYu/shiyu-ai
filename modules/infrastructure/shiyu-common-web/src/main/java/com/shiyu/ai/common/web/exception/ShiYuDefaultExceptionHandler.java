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
 * 全局异常兜底处理器：把参数绑定/校验失败、请求格式错误、业务异常与未预期异常
 * 统一转换为 {@code Result} 失败响应，原始异常细节只记日志、不回显给客户端。
 *
 * <p>异常处理优先级（数字越小越先响应）：{@code MybatisExceptionHandler}
 *（{@link Ordered#HIGHEST_PRECEDENCE}，只处理数据库专属异常）与
 * {@code SaTokenExceptionHandler}（{@link Ordered#HIGHEST_PRECEDENCE} + 1，只处理
 * Sa-Token 认证异常）先于本处理器；其余异常由本处理器统一响应，不依赖 Spring
 * 扫描顺序。参数与状态冲突使用固定业务码加原始异常信息，不按异常消息子串猜测状态码。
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
     * 表单/查询参数绑定失败（如类型不符、必填缺失）：逐字段拼接
     * {@code 字段:校验消息} 作为提示，无字段错误时回退异常消息。
     *
     * @param e 绑定异常
     * @param bindingResult 本次绑定的校验结果，取其中的字段错误
     * @return 业务码 {@code ERR_10006}（10006）的失败响应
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
     * 方法参数上的 Bean Validation 约束校验失败：只回固定提示，不回显具体约束细节。
     *
     * @param e 约束校验异常
     * @return 业务码 {@code ERR_10007}（10007）的失败响应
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
     * 请求体无法解析（如 JSON 语法错误、字段类型不符）。
     *
     * @param e 请求体不可读异常
     * @return 业务码 {@code BAD_REQUEST}（400）的失败响应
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
    * 必填请求参数或 multipart 请求部件缺失。
    *
    * @param e 参数/部件缺失异常（两种异常共用本处理）
    * @return 业务码 {@code BAD_REQUEST}（400）的失败响应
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
    * 请求 {@code Content-Type} 不被支持，或响应无法生成客户端 {@code Accept} 要求的媒体类型。
    *
    * @param e 媒体类型不支持/不可接受异常（两种异常共用本处理）
    * @return 业务码 {@code BAD_REQUEST}（400）的失败响应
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
     * 路径/查询参数类型转换失败（如把非数字传给 {@code Long} 参数），提示中带参数名。
     *
     * @param e 参数类型不匹配异常
     * @return 业务码 {@code BAD_REQUEST}（400）的失败响应
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public Result<String> exception(MethodArgumentTypeMismatchException e) {
        return Result.fail(BizResultCode.BAD_REQUEST, "请求参数格式不正确: " + e.getName());
    }

    /**
     * 透传代码中显式抛出的 HTTP 状态：状态码取异常自带值，消息优先用 reason，
     * reason 为空时用状态码文本。
     *
     * @param e 带 HTTP 状态的异常
     * @return 状态码与消息均取自异常的失败响应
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
     * 请求路径没有对应的静态资源或接口。
     *
     * @param e 资源不存在异常
     * @return 业务码 {@code NOT_FOUND}（404）的失败响应
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public Result<String> exception(NoResourceFoundException e) {
        return Result.fail(BizResultCode.NOT_FOUND, "资源不存在");
    }

    /**
     * 安全校验拦截（如越权访问）：只回固定提示，不泄露拦截原因。
     *
     * @param e 安全异常
     * @return 业务码 {@code FORBIDDEN}（403）的失败响应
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
     * 参数值不合法（业务代码显式抛出的 {@link IllegalArgumentException}），
     * 异常消息直接作为提示回显。
     *
     * @param e 参数不合法异常
     * @return 状态码 422 的失败响应
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public Result<String> invalidArgument(IllegalArgumentException e) {
        return Result.common(null, 422, e.getMessage(), false);
    }

    /**
     * 当前状态不允许该操作（业务代码显式抛出的 {@link IllegalStateException}），
     * 异常消息直接作为提示回显。
     *
     * @param e 状态冲突异常
     * @return 状态码 409 的失败响应
     */
    @ExceptionHandler(IllegalStateException.class)
    public Result<String> invalidState(IllegalStateException e) {
        return Result.common(null, 409, e.getMessage(), false);
    }

    /**
     * 业务异常：异常自带业务码时用其码与消息，否则回退通用业务码 {@code ERR_10009}。
     *
     * @param e 业务异常
     * @return 业务码取自异常（缺失时 10009）的失败响应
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
     * 已知基础异常：以 error 级别记录，失败响应只带异常消息、不带业务码。
     *
     * @param e 基础异常
     * @return 消息取自异常的失败响应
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
     * 兜底处理未被上面任何处理器覆盖的异常：以 error 级别记录，
     * 对外只回固定提示，避免泄露内部错误细节。
     *
     * @param e 未预期异常
     * @return 业务码 {@code ERROR}（500）的失败响应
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
