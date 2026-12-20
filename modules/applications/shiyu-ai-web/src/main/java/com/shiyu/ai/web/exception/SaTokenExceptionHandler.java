package com.shiyu.ai.web.exception;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.exception.NotRoleException;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.enums.BizResultCode;

import lombok.extern.slf4j.Slf4j;

import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Sa-Token 鉴权异常的统一翻译（优先级仅次于最高）：未登录/令牌失效按原因给出具体文案并
 * 返回 UNAUTHORIZED（HTTP 401），权限或角色不足返回 FORBIDDEN（HTTP 403）；响应体
 * 业务码不变。日志记认证失败类型与所缺权限码/角色（不敏感），不记令牌内容。
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
@RestControllerAdvice
public class SaTokenExceptionHandler {

    /** 未登录或 Token 无效 */
    @ExceptionHandler(NotLoginException.class)
    public ResponseEntity<Result<Void>> handleNotLoginException(NotLoginException e) {
        String message =
                switch (e.getType()) {
                    case NotLoginException.NOT_TOKEN -> "未提供认证令牌";
                    case NotLoginException.INVALID_TOKEN -> "认证令牌无效或已过期";
                    case NotLoginException.TOKEN_TIMEOUT -> "认证令牌已过期，请重新登录";
                    case NotLoginException.BE_REPLACED -> "您的账号已在其他设备登录，请重新登录";
                    case NotLoginException.KICK_OUT -> "您的账号已被强制下线";
                    default -> "未登录或登录已失效";
                };

        log.warn("认证失败: type={}, message={}", e.getType(), message);
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Result.fail(BizResultCode.UNAUTHORIZED, message));
    }

    /** 权限不足 */
    @ExceptionHandler(NotPermissionException.class)
    public ResponseEntity<Result<Void>> handleNotPermissionException(NotPermissionException e) {
        log.warn("权限不足: permission={}", e.getPermission());
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.fail(BizResultCode.FORBIDDEN, BizResultCode.FORBIDDEN.getMsg()));
    }

    /** 角色不足 */
    @ExceptionHandler(NotRoleException.class)
    public ResponseEntity<Result<Void>> handleNotRoleException(NotRoleException e) {
        log.warn("角色不足: role={}", e.getRole());
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.fail(BizResultCode.FORBIDDEN, "角色权限不足，请联系管理员"));
    }
}
