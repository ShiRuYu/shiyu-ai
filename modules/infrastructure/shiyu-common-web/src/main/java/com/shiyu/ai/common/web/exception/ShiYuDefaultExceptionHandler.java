package com.shiyu.ai.common.web.exception;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.enums.BizResultCode;
import com.shiyu.ai.common.foundation.exception.BaseBizException;
import com.shiyu.ai.common.foundation.exception.base.BaseException;
import com.shiyu.ai.common.web.filter.RequestBodyTooLargeException;
import com.shiyu.ai.kernel.error.ControlFlowSignalException;
import com.shiyu.ai.kernel.error.DomainAccessDeniedException;
import com.shiyu.ai.kernel.error.DomainException;

import jakarta.validation.ConstraintViolationException;

import lombok.extern.slf4j.Slf4j;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
 * 响应体业务码与文案保持不变，HTTP 状态码按错误类型真实返回（参数 400、
 * 认证 401、权限 403、不存在 404、状态冲突 409、业务拒绝 422、系统故障 500），
 * 使监控、网关与前端拦截器能按状态码识别失败。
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
        log.debug("客户端已断开流式响应: {}", e.getMessage());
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
    public ResponseEntity<Result<String>> exception(BindException e, BindingResult bindingResult) {
        String detail = getBindingResult(e, bindingResult);
        log.warn("请求参数绑定失败: code={}, fields={}", BizResultCode.ERR_10006.getCode(), detail);
        return respond(HttpStatus.BAD_REQUEST, Result.fail(BizResultCode.ERR_10006, detail));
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
        // 无字段错误时不回显绑定异常原文（可能含对象/类型内部细节）。
        return "请求参数有误";
    }

    /**
     * 方法参数上的 Bean Validation 约束校验失败：只回固定提示，不回显具体约束细节。
     *
     * @param e 约束校验异常
     * @return 业务码 {@code ERR_10007}（10007）的失败响应
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Result<String>> exception(ConstraintViolationException e) {
        log.warn(
                "请求参数校验失败: code={}, violations={}",
                BizResultCode.ERR_10007.getCode(),
                e.getConstraintViolations().stream()
                        .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                        .toList());
        return respond(HttpStatus.BAD_REQUEST, Result.fail(BizResultCode.ERR_10007, "请求参数校验失败"));
    }

    /**
     * 请求体无法解析（如 JSON 语法错误、字段类型不符）。
     *
     * <p>根因是请求体超过内存缓冲上限时改映射 413：MVC 读体时包装器抛出的
     * {@link RequestBodyTooLargeException} 会被 Spring 包进本异常，按格式错误
     * 回 400 会误导调用方改格式而非减体积。
     *
     * @param e 请求体不可读异常
     * @return 业务码 {@code BAD_REQUEST}（400）的失败响应；超限时为 413
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Result<String>> exception(HttpMessageNotReadableException e) {
        RequestBodyTooLargeException tooLarge = findCause(e, RequestBodyTooLargeException.class);
        if (tooLarge != null) {
            return requestBodyTooLarge(tooLarge);
        }
        log.warn(
                "请求体格式不正确: code={}, message={}, causeType={}",
                BizResultCode.BAD_REQUEST.getCode(),
                e.getMessage(),
                causeType(e));
        return respond(HttpStatus.BAD_REQUEST, Result.fail(BizResultCode.BAD_REQUEST, "请求体格式不正确"));
   }

    /**
     * 请求体超过内存缓冲上限（未被 Spring 包装、直接逃逸到 MVC 边界时）。
     *
     * @param e 请求体超限异常
     * @return 业务码与 HTTP 状态均为 413 的失败响应
     */
    @ExceptionHandler(RequestBodyTooLargeException.class)
    public ResponseEntity<Result<String>> exception(RequestBodyTooLargeException e) {
        return requestBodyTooLarge(e);
    }

    /** 413 统一响应：业务码与 HTTP 状态均为 413，文案固定不回显上限细节。 */
    private ResponseEntity<Result<String>> requestBodyTooLarge(RequestBodyTooLargeException e) {
        log.warn("请求体超过上限: code=413, maxBodyBytes={}", e.getMaxBodyBytes());
        return respond(
                HttpStatus.CONTENT_TOO_LARGE, Result.common(null, 413, "请求体过大", false));
    }

    /** 沿 cause 链查找指定类型异常，找到返回该异常，否则返回 null。 */
    private <T extends Throwable> T findCause(Throwable e, Class<T> type) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }
        }
        return null;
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
   public ResponseEntity<Result<String>> missingRequestPart(Exception e) {
       log.warn(
                "请求参数缺失: code={}, parameter={}, errorType={}",
                BizResultCode.BAD_REQUEST.getCode(),
                missingParameterName(e),
                e.getClass().getSimpleName());
        return respond(HttpStatus.BAD_REQUEST, Result.fail(BizResultCode.BAD_REQUEST, "请求参数不完整"));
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
   public ResponseEntity<Result<String>> unsupportedMediaType(Exception e) {
       log.warn(
                "请求内容类型不正确: code={}, message={}",
                BizResultCode.BAD_REQUEST.getCode(),
                e.getMessage());
        return respond(HttpStatus.BAD_REQUEST, Result.fail(BizResultCode.BAD_REQUEST, "请求内容类型不正确"));
    }

    /**
     * 路径/查询参数类型转换失败（如把非数字传给 {@code Long} 参数），提示中带参数名。
     *
     * @param e 参数类型不匹配异常
     * @return 业务码 {@code BAD_REQUEST}（400）的失败响应
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Result<String>> exception(MethodArgumentTypeMismatchException e) {
        log.warn(
                "请求参数类型不匹配: code={}, parameter={}, requiredType={}",
                BizResultCode.BAD_REQUEST.getCode(),
                e.getName(),
                e.getRequiredType() == null ? null : e.getRequiredType().getSimpleName());
        return respond(
                HttpStatus.BAD_REQUEST,
                Result.fail(BizResultCode.BAD_REQUEST, "请求参数格式不正确: " + e.getName()));
    }

    /**
     * 透传代码中显式抛出的 HTTP 状态：状态码取异常自带值，消息优先用 reason，
     * reason 为空时用状态码文本。
     *
     * @param e 带 HTTP 状态的异常
     * @return 状态码与消息均取自异常的失败响应
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Result<String>> exception(ResponseStatusException e) {
        // 5xx 的 reason 可能含内部细节（如文件路径、连接串），只回固定文案；
        // 4xx reason 是代码显式给调用方的拒绝原因，保留。
        String message =
                e.getStatusCode().is5xxServerError()
                        ? "服务器内部错误"
                        : e.getReason() == null || e.getReason().isBlank()
                                ? e.getStatusCode().toString()
                                : e.getReason();
        log.warn("显式 HTTP 状态异常: status={}, reason={}", e.getStatusCode().value(), message);
        return respond(
                HttpStatus.valueOf(e.getStatusCode().value()),
                Result.common(null, e.getStatusCode().value(), message, false));
    }

    /**
     * 请求路径没有对应的静态资源或接口。
     *
     * @param e 资源不存在异常
     * @return 业务码 {@code NOT_FOUND}（404）的失败响应
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Result<String>> exception(NoResourceFoundException e) {
        String resourcePath = e.getResourcePath();
        if (resourcePath != null
                && (resourcePath.endsWith(".map")
                        || resourcePath.endsWith(".ico")
                        || resourcePath.endsWith(".css")
                        || resourcePath.endsWith(".js"))) {
            log.debug("静态资源不存在: resourcePath={}", resourcePath);
        } else {
            log.warn(
                    "资源不存在: code={}, resourcePath={}",
                    BizResultCode.NOT_FOUND.getCode(),
                    resourcePath);
        }
        return respond(HttpStatus.NOT_FOUND, Result.fail(BizResultCode.NOT_FOUND, "资源不存在"));
    }

    /**
     * 安全校验拦截（如越权访问）：只回固定提示，不泄露拦截原因。
     *
     * @param e 安全异常
     * @return 业务码 {@code FORBIDDEN}（403）的失败响应
     */
    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<Result<String>> exception(SecurityException e) {
        log.warn(
                "安全拦截: code={}, message={}, causeType={}",
                BizResultCode.FORBIDDEN.getCode(),
                e.getMessage(),
                causeType(e));
        return respond(HttpStatus.FORBIDDEN, Result.fail(BizResultCode.FORBIDDEN, "无权限执行该操作"));
    }

    /**
     * 参数值不合法（业务代码显式抛出的 {@link IllegalArgumentException}），
     * 异常消息直接作为提示回显。
     *
     * @param e 参数不合法异常
     * @return 业务码与 HTTP 状态均为 422 的失败响应
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Result<String>> invalidArgument(IllegalArgumentException e) {
        log.warn("参数不合法: code=422, message={}, causeType={}", e.getMessage(), causeType(e));
        return respond(
                HttpStatus.UNPROCESSABLE_CONTENT,
                Result.common(null, 422, e.getMessage(), false));
    }

    /**
     * 当前状态不允许该操作（业务代码显式抛出的 {@link IllegalStateException}），
     * 异常消息直接作为提示回显。
     *
     * @param e 状态冲突异常
     * @return 业务码与 HTTP 状态均为 409 的失败响应
     */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Result<String>> invalidState(IllegalStateException e) {
        log.warn("状态冲突: code=409, message={}, causeType={}", e.getMessage(), causeType(e));
        return respond(HttpStatus.CONFLICT, Result.common(null, 409, e.getMessage(), false));
    }

    /**
     * 业务异常：异常自带业务码时用其码与消息，否则回退通用业务码 {@code ERR_10009}。
     *
     * @param e 业务异常
     * @return 业务码取自异常（缺失时 10009）的失败响应
     */
    @ExceptionHandler(BaseBizException.class)
    public ResponseEntity<Result<String>> exception(BaseBizException e) {
        log.warn(
                "业务异常: code={}, errorType={}, message={}, detail={}, causeType={},"
                        + " causeMessage={}",
                e.getCode(),
                e.getClass().getSimpleName(),
                e.getMessage(),
                e.getDetailMessage(),
                causeType(e),
                causeMessage(e));
        HttpStatus status = bizStatus(e);
        if (e.getCode() != null && e.getCode() >= 500 && e.getCode() <= 599) {
            // 整型码本身是 5xx 的是内部故障包装（如上游 provider 失败收敛进
            // 本树后以 500 为码），消息可能含内部细节，只回固定文案，与收敛前
            // 落入兜底 500 分支的响应一致；无码带根因的既有口径不变（见下）。
            return respond(status, Result.fail(BizResultCode.ERROR, "服务器内部错误"));
        }
        if (e.getCode() != null) {
            return respond(status, Result.common(null, e.getCode(), e.getMessage(), false));
        }
        return respond(status, Result.fail(BizResultCode.ERR_10009, e.getMessage()));
    }

    /**
     * 已知基础异常：以 error 级别记录，失败响应只回固定文案，
     * 异常消息可能含内部细节（如文件路径），不回显给客户端。
     *
     * @param e 基础异常
     * @return 消息取自异常的失败响应
     */
    @ExceptionHandler(BaseException.class)
    public ResponseEntity<Result<String>> exception(BaseException e) {
        log.error(
                "已知异常: module={}, messageCode={}, message={}",
                e.getModule(),
                e.getMessageCode(),
                e.getMessage(),
                e);
        return respond(
                HttpStatus.INTERNAL_SERVER_ERROR,
                Result.fail(BizResultCode.ERROR, "服务器内部错误"));
    }

    /**
     * 兜底处理未被上面任何处理器覆盖的异常：以 error 级别记录，
     * 对外只回固定提示，避免泄露内部错误细节。
     *
     * @param e 未预期异常
     * @return 业务码 {@code ERROR}（500）的失败响应
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<String>> exception(Exception e) {
        log.error("未处理异常: code={}", BizResultCode.ERROR.getCode(), e);
        return respond(
                HttpStatus.INTERNAL_SERVER_ERROR,
                Result.fail(BizResultCode.ERROR, "服务器内部错误"));
    }


    /**
     * 控制流信号（审批等待、暂停、取消、超时等）本应被上层捕获并翻译为状态，
     * 不应到达 HTTP 边界；意外逃逸时按未预期异常处理，只回固定文案，
     * 与信号异常收敛进异常树之前落入兜底分支的 500 映射一致。
     *
     * @param e 控制流信号异常
     * @return 业务码 {@code ERROR}（500）的失败响应
     */
    @ExceptionHandler(ControlFlowSignalException.class)
    public ResponseEntity<Result<String>> exception(ControlFlowSignalException e) {
        log.error("控制流信号逃逸到 HTTP 边界: code={}, message={}", e.code(), e.getMessage(), e);
        return respond(
                HttpStatus.INTERNAL_SERVER_ERROR,
                Result.fail(BizResultCode.ERROR, "服务器内部错误"));
    }

    /**
     * 领域异常：稳定 code 写入响应体 error 字段供前端/调用方机器识别，message 回显；
     * 访问拒绝映射 403，其余领域拒绝映射 422，不再落入兜底变 500 通用文案。
     *
     * @param e 领域异常
     * @return 业务码为 HTTP 状态、error 为领域 code 的失败响应
     */
    @ExceptionHandler(DomainException.class)
    public ResponseEntity<Result<String>> exception(DomainException e) {
        HttpStatus status =
                e instanceof DomainAccessDeniedException
                        ? HttpStatus.FORBIDDEN
                        : HttpStatus.UNPROCESSABLE_CONTENT;
        log.warn(
                "领域异常: code={}, status={}, message={}, causeType={}, causeMessage={}",
                e.code(),
                status.value(),
                e.getMessage(),
                causeType(e),
                causeMessage(e));
        return respond(
                status, Result.common(null, status.value(), e.getMessage(), e.code(), false));
    }

    /** 以真实 HTTP 状态包装失败响应体，响应体业务码与文案不变。 */
    private ResponseEntity<Result<String>> respond(HttpStatus status, Result<String> body) {
        return ResponseEntity.status(status).body(body);
    }

    /**
     * 业务异常的 HTTP 状态映射：业务码本身是 HTTP 状态时用其值；权限类业务码
     * （11003 无权限、11004 越权）映射 403；无业务码但带根因的视为系统故障包装
     * （如存储/登录系统异常）映射 500；其余业务拒绝映射 422。
     */
    private HttpStatus bizStatus(BaseBizException e) {
        Integer code = e.getCode();
        if (code != null && code >= 400 && code <= 599) {
            return HttpStatus.valueOf(code);
        }
        if (code != null && (code == 11003 || code == 11004)) {
            return HttpStatus.FORBIDDEN;
        }
        if (code == null && e.getCause() != null) {
            return HttpStatus.INTERNAL_SERVER_ERROR;
        }
        return HttpStatus.UNPROCESSABLE_CONTENT;
    }

    /** 缺失参数名：普通参数与 multipart 部件分别取各自的名称字段。 */
    private String missingParameterName(Exception e) {
        if (e instanceof MissingServletRequestParameterException missing) {
            return missing.getParameterName();
        }
        if (e instanceof MissingServletRequestPartException missing) {
            return missing.getRequestPartName();
        }
        return null;
    }

    /** 根因异常类型简单名，无根因时为 null，供 warn 日志定位而不打堆栈。 */
    private String causeType(Throwable e) {
        return e.getCause() == null ? null : e.getCause().getClass().getSimpleName();
    }

    /** 根因异常消息，无根因时为 null。 */
    private String causeMessage(Throwable e) {
        return e.getCause() == null ? null : e.getCause().getMessage();
    }
}
