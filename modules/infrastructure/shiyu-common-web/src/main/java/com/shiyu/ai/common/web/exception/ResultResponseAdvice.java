package com.shiyu.ai.common.web.exception;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.interceptor.WebInvokeInterceptor;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.MDC;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * {@code Result} 响应体增强：写入当前 traceId（响应体字段与 {@code X-Trace-Id}
 * 头），失败 Result 把业务码与消息写入请求属性，供访问日志与审计在 HTTP 状态
 * 仍为 200（控制器直返失败）时判定真实失败。不改响应体结构与 HTTP 状态码：
 * 异常路径的状态码由各异常处理器真实返回，控制器直返保持原契约。
 */
@RestControllerAdvice
public class ResultResponseAdvice implements ResponseBodyAdvice<Result<?>> {

    /**
     * 只增强返回类型为 {@code Result} 的响应，流式/Map 等其他响应体不触碰。
     *
     * @param returnType 处理器方法返回类型
     * @param converterType 选中的消息转换器类型，未使用
     * @return 返回类型可赋给 {@code Result} 时为 true
     */
    @Override
    public boolean supports(
            MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return Result.class.isAssignableFrom(returnType.getParameterType());
    }

    /**
     * 写出前补 traceId 并标记失败：traceId 取 MDC（入口拦截器写入），响应头缺失
     * 时回写；失败 Result 的业务码/消息写入请求属性供拦截器与审计判定。
     *
     * @param body 待写出的响应体，可为 null
     * @param returnType 处理器方法返回类型，未使用
     * @param selectedContentType 选中的媒体类型，未使用
     * @param selectedConverterType 选中的消息转换器类型，未使用
     * @param request 当前请求，取 servlet 请求写属性
     * @param response 当前响应，回写 traceId 头
     * @return 增强后的响应体（原对象）
     */
    @Override
    public Result<?> beforeBodyWrite(
            Result<?> body,
            MethodParameter returnType,
            MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType,
            ServerHttpRequest request,
            ServerHttpResponse response) {
        if (body == null) {
            return null;
        }
        String traceId = MDC.get("traceId");
        if (traceId != null && !traceId.isBlank()) {
            if (body.getTraceId() == null) {
                body.setTraceId(traceId);
            }
            if (!response.getHeaders().containsHeader(WebInvokeInterceptor.TRACE_ID_HEADER)) {
                response.getHeaders().set(WebInvokeInterceptor.TRACE_ID_HEADER, traceId);
            }
        }
        if (!body.isSuccess() && request instanceof ServletServerHttpRequest servletRequest) {
            HttpServletRequest httpRequest = servletRequest.getServletRequest();
            httpRequest.setAttribute(WebInvokeInterceptor.RESULT_FAILURE_CODE, body.getCode());
            httpRequest.setAttribute(
                    WebInvokeInterceptor.RESULT_FAILURE_MESSAGE, body.getMessage());
        }
        return body;
    }
}
