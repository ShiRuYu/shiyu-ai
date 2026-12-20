package com.shiyu.ai.common.foundation.api;

import com.shiyu.ai.common.foundation.enums.BizResultCode;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import org.slf4j.MDC;

/**
 * 接口统一响应信封：业务码、数据、提示消息、错误信息、成功标志与链路追踪标识。
 *
 * <p>成功/失败优先用 {@code success}/{@code fail} 工厂方法构造，码与消息取自
 * {@link BizResultCode}；{@code common} 为全字段拼装的底层入口。
 *
 * @param <T> 响应数据类型
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Result<T> {
    /** 响应码 */
    private Integer code;

    /** 查询数据 */
    private T data;

    /** 描述 */
    private String message;

    /** 错误信息（与 message 内容一致时不再冗余存储） */
    private String error;

    /** 是否成功 */
    private boolean success;

    /** 链路追踪标识，取自当前线程 MDC 的 traceId；无请求上下文时为 null。 */
    private String traceId;

    /**
     * 全字段拼装响应信封，其余工厂方法最终都汇聚到这里。
     *
     * @param data 响应数据，可为 null
     * @param code 业务响应码
     * @param message 提示消息
     * @param error 错误信息，可为 null
     * @param success 是否成功
     * @return 拼装好的响应信封
     */
    public static <T> Result<T> common(
            T data, Integer code, String message, String error, boolean success) {
        Result<T> result = new Result<>();
        result.setCode(code);
        result.setData(data);
        result.setError(error);
        result.setMessage(message);
        result.setSuccess(success);
        result.setTraceId(MDC.get("traceId"));
        return result;
    }

    /**
     * 拼装无独立错误信息的响应信封（error 置 null）。
     *
     * @param data 响应数据，可为 null
     * @param code 业务响应码
     * @param message 提示消息
     * @param success 是否成功
     * @return 拼装好的响应信封
     */
    public static <T> Result<T> common(T data, Integer code, String message, boolean success) {
        return common(data, code, message, null, success);
    }

    /**
     * 按指定结果码构造无数据的成功响应，消息取结果码文案。
     *
     * @param resultCode 结果码，提供响应码与消息
     * @return success=true、data=null 的响应
     */
    public static <T> Result<T> success(BizResultCode resultCode) {
        return common(null, resultCode.getCode(), resultCode.getMsg(), true);
    }

    /**
     * 按指定结果码构造带数据的成功响应，消息取结果码文案。
     *
     * @param resultCode 结果码，提供响应码与消息
     * @param data 响应数据
     * @return success=true 的响应
     */
    public static <T> Result<T> success(BizResultCode resultCode, T data) {
        return common(data, resultCode.getCode(), resultCode.getMsg(), true);
    }

    /**
     * 按指定结果码构造无数据的失败响应，消息取结果码文案。
     *
     * @param resultCode 结果码，提供响应码与消息
     * @return success=false、data=null 的响应
     */
    public static <T> Result<T> fail(BizResultCode resultCode) {
        return common(null, resultCode.getCode(), resultCode.getMsg(), false);
    }

    /**
     * 按指定结果码构造带数据的失败响应（如校验明细），消息取结果码文案。
     *
     * @param resultCode 结果码，提供响应码与消息
     * @param data 随失败返回的数据
     * @return success=false 的响应
     */
    public static <T> Result<T> fail(BizResultCode resultCode, T data) {
        return common(data, resultCode.getCode(), resultCode.getMsg(), false);
    }

    /**
     * 按指定结果码构造失败响应，但消息改用调用方文案覆盖结果码文案。
     *
     * @param resultCode 结果码，仅提供响应码
     * @param message 面向调用方的失败说明
     * @return success=false、data=null 的响应
     */
    public static <T> Result<T> fail(BizResultCode resultCode, String message) {
        return common(null, resultCode.getCode(), message, null, false);
    }

    /**
     * 无数据成功响应，码与消息取 {@link BizResultCode#SUC}（200/成功）。
     *
     * @return success=true、data=null 的响应
     */
    public static <T> Result<T> success() {
        return success(BizResultCode.SUC);
    }

    /**
     * 带数据成功响应，码与消息取 {@link BizResultCode#SUC}（200/成功）。
     *
     * @param data 响应数据
     * @return success=true 的响应
     */
    public static <T> Result<T> success(T data) {
        return success(BizResultCode.SUC, data);
    }

    /**
     * 无数据失败响应，码与消息取 {@link BizResultCode#ERROR}（500/系统内部错误）。
     *
     * @return success=false、data=null 的响应
     */
    public static <T> Result<T> fail() {
        return fail(BizResultCode.ERROR);
    }

    /**
     * 带数据失败响应，码与消息取 {@link BizResultCode#ERROR}（500/系统内部错误）。
     *
     * @param data 随失败返回的数据
     * @return success=false 的响应
     */
    public static <T> Result<T> fail(T data) {
        return fail(BizResultCode.ERROR, data);
    }

    /**
     * 业务失败响应：码取 {@link BizResultCode#ERR_10009}（10009/业务异常），消息用调用方文案。
     *
     * @param message 面向调用方的失败说明
     * @return success=false、data=null 的响应
     */
    public static <T> Result<T> fail(String message) {
        return fail(BizResultCode.ERR_10009, message);
    }
}
