package com.shiyu.ai.agent.implementation.event.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.shiyu.ai.kernel.event.DomainEvent;

/**
 * 审计事件：一次需审计的操作结束后由 {@code AuditService} 经统一
 * {@code DomainEventPublisher} 以信封发布，事件类型 {@code AUDIT}，
 * {@code AuditEventListener} 将其落成审计日志记录；构造器带 {@code @JsonCreator}，
 * outbox/Kafka 投递的信封 JSON 可反序列化回本事件。租户与用户归属由信封承载，
 * 本事件只带操作本身；详情为 JSON 字符串，结果如 {@code SUCCESS}、{@code FAILED}。
 */
public class AuditEvent implements DomainEvent {

    /** 动作名，如创建、更新、删除类操作标识。 */
    private final String action;
    /** 被操作对象的类型，如 Agent、版本等。 */
    private final String targetType;
    /** 被操作对象的标识。 */
    private final String targetId;
    /** 操作详情的 JSON 字符串，可为空。 */
    private final String detail;
    /** 操作来源 IP，可为空。 */
    private final String ip;
    /** 操作结果，如 {@code SUCCESS}、{@code FAILED}。 */
    private final String result;
    /** 失败时的错误信息，成功时为空。 */
    private final String errorMsg;
    /** 操作耗时，单位毫秒；快捷成功记录为 0。 */
    private final long durationMs;

    /**
     * 构造审计事件，字段与审计日志记录一一对应（租户与用户在信封上）。
     *
     * @param action 动作名
     * @param targetType 被操作对象的类型
     * @param targetId 被操作对象的标识
     * @param detail 操作详情的 JSON 字符串，可为空
     * @param ip 操作来源 IP，可为空
     * @param result 操作结果，如 {@code SUCCESS}、{@code FAILED}
     * @param errorMsg 失败时的错误信息，成功时为空
     * @param durationMs 操作耗时，单位毫秒
     */
    @JsonCreator
    public AuditEvent(
            @JsonProperty("action") String action,
            @JsonProperty("targetType") String targetType,
            @JsonProperty("targetId") String targetId,
            @JsonProperty("detail") String detail,
            @JsonProperty("ip") String ip,
            @JsonProperty("result") String result,
            @JsonProperty("errorMsg") String errorMsg,
            @JsonProperty("durationMs") long durationMs) {
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.detail = detail;
        this.ip = ip;
        this.result = result;
        this.errorMsg = errorMsg;
        this.durationMs = durationMs;
    }

    /** 返回事件类型字符串。 */
    @Override
    public String eventType() {
        return "AUDIT";
    }

    /** 返回动作名。 */
    public String getAction() {
        return action;
    }

    /** 返回被操作对象的类型。 */
    public String getTargetType() {
        return targetType;
    }

    /** 返回被操作对象的标识。 */
    public String getTargetId() {
        return targetId;
    }

    /** 返回操作详情 JSON 字符串，可为空。 */
    public String getDetail() {
        return detail;
    }

    /** 返回操作来源 IP，可为空。 */
    public String getIp() {
        return ip;
    }

    /** 返回操作结果。 */
    public String getResult() {
        return result;
    }

    /** 返回错误信息，成功时为空。 */
    public String getErrorMsg() {
        return errorMsg;
    }

    /** 返回操作耗时，单位毫秒。 */
    public long getDurationMs() {
        return durationMs;
    }
}
