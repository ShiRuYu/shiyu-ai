package com.shiyu.ai.common.foundation.utils;

import lombok.AllArgsConstructor;
import lombok.Getter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.MessageFormatter;

/**
 * 按用途分类的日志器枚举：通用/Web/系统/业务/审计/安全/AI/工具/知识/任务/集成/性能/数据库/错误，
 * 各自绑定同名 SLF4J Logger，消息支持 {} 占位符。
 */
@Getter
@AllArgsConstructor
public enum LoggerUtil {
    COMMON_LOGGER(LoggerFactory.getLogger("COMMON_LOGGER")),
    WEB_LOGGER(LoggerFactory.getLogger("WEB_LOGGER")),
    SYSTEM_LOGGER(LoggerFactory.getLogger("SYSTEM_LOGGER")),
    BUSINESS_LOGGER(LoggerFactory.getLogger("BUSINESS_LOGGER")),
    AUDIT_LOGGER(LoggerFactory.getLogger("AUDIT_LOGGER")),
    SECURITY_LOGGER(LoggerFactory.getLogger("SECURITY_LOGGER")),
    AI_LOGGER(LoggerFactory.getLogger("AI_LOGGER")),
    TOOL_LOGGER(LoggerFactory.getLogger("TOOL_LOGGER")),
    KNOWLEDGE_LOGGER(LoggerFactory.getLogger("KNOWLEDGE_LOGGER")),
    TASK_LOGGER(LoggerFactory.getLogger("TASK_LOGGER")),
    INTEGRATION_LOGGER(LoggerFactory.getLogger("INTEGRATION_LOGGER")),
    PERFORMANCE_LOGGER(LoggerFactory.getLogger("PERFORMANCE_LOGGER")),
    DATABASE_LOGGER(LoggerFactory.getLogger("DATABASE_LOGGER")),
    ERROR_LOGGER(LoggerFactory.getLogger("ERROR_LOGGER")),
    ;

    /** 本分类绑定的 SLF4J Logger。 */
    private final Logger normalLogger;

    /** 以 INFO 级别记录已拼好的消息。
     *
     * @param message 日志消息
     */
    public void info(String message) {
        normalLogger.info(message);
    }

    /** 以 INFO 级别记录消息，{} 占位符由参数填充。
     *
     * @param message 带占位符的日志模板
     * @param objects 占位符参数
     */
    public void info(String message, Object... objects) {
        normalLogger.info(msgHandle(message, objects));
    }

    /** 以 WARN 级别记录已拼好的消息。
     *
     * @param message 日志消息
     */
    public void warn(String message) {
        normalLogger.warn(message);
    }

    /** 以 WARN 级别记录消息，{} 占位符由参数填充。
     *
     * @param message 带占位符的日志模板
     * @param objects 占位符参数
     */
    public void warn(String message, Object... objects) {
        normalLogger.warn(msgHandle(message, objects));
    }

    /** 以 DEBUG 级别记录消息，{} 占位符由参数填充。
     *
     * @param message 带占位符的日志模板
     * @param objects 占位符参数
     */
    public void debug(String message, Object... objects) {
        normalLogger.debug(msgHandle(message, objects));
    }

    /** 以 ERROR 级别记录已拼好的消息。
     *
     * @param message 日志消息
     */
    public void error(String message) {
        normalLogger.error(message);
    }

    /** 以 ERROR 级别记录消息；参数中若含 Throwable，取最后一个一并打印堆栈。
     *
     * @param message 带 {} 占位符的日志模板
     * @param objects 占位符参数，可含异常
     */
    public void error(String message, Object... objects) {
        Throwable throwable = getThrowable(objects);
        normalLogger.error(msgHandle(message, objects), throwable);
    }

    /** 以 ERROR 级别记录消息并打印指定异常堆栈。
     *
     * @param throwable 要打印堆栈的异常
     * @param message 带 {} 占位符的日志模板
     * @param objects 占位符参数
     */
    public void error(Throwable throwable, String message, Object... objects) {
        normalLogger.error(msgHandle(message, objects), throwable);
    }

    private Throwable getThrowable(Object[] objects) {
        Throwable throwable = null;
        for (Object object : objects) {
            if (object instanceof Throwable ofThrowable) {
                throwable = ofThrowable;
            }
        }
        return throwable;
    }

    private String msgHandle(String message, Object[] objects) {
        return MessageFormatter.arrayFormat(message, objects).getMessage();
    }
}
