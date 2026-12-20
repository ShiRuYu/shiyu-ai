package com.shiyu.ai.agent.contract;

import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/**
 * 失败摘要：把异常链压成一行可落库文本，格式为
 * {@code [根因类型] 根因消息（经 顶层类型: 顶层消息）}，顶层与根因相同时省略括号段。
 *
 * <p>落库点（执行记录、节点执行历史）只存单个字符串时用它替代裸 {@code getMessage()}：
 * 顶层常是「节点执行失败: nodeId=…」这类带节点身份的包装，根因类型与消息在 cause 里，
 * 两段都保留才能事后定位。{@link ExecutionException}/{@link CompletionException}
 * 这类无信息异步包装在找根因时跳过。摘要截断到 {@value #MAX_LENGTH} 字符，
 * 与仓内 error_message 列的最小宽度（2000）对齐，无界 VARCHAR 列也不会被超长消息撑爆。
 */
public final class FailureSummary {

    /** 摘要最大长度，超出截断并以省略号结尾。 */
    public static final int MAX_LENGTH = 2000;

    private FailureSummary() {}

    /**
     * 生成失败摘要。
     *
     * @param failure 失败异常，为空返回 {@code null}（保持落库点原有的空语义）
     * @return 一行摘要，含根因类型与消息；顶层包装与根因不同时附顶层类型与消息
     */
    public static String summarize(Throwable failure) {
        if (failure == null) {
            return null;
        }
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        StringBuilder summary = new StringBuilder();
        summary.append('[').append(root.getClass().getSimpleName()).append("] ");
        summary.append(messageOf(root));
        if (failure != root && !isAsyncWrapper(failure)) {
            summary.append("（经 ")
                    .append(failure.getClass().getSimpleName())
                    .append(": ")
                    .append(messageOf(failure))
                    .append('）');
        }
        if (root.getSuppressed().length > 0) {
            Throwable suppressed = root.getSuppressed()[0];
            summary.append("（附加: ")
                    .append(suppressed.getClass().getSimpleName())
                    .append(": ")
                    .append(messageOf(suppressed))
                    .append('）');
        }
        String text = summary.toString();
        return text.length() <= MAX_LENGTH ? text : text.substring(0, MAX_LENGTH - 1) + "…";
    }

    private static boolean isAsyncWrapper(Throwable failure) {
        return failure instanceof ExecutionException || failure instanceof CompletionException;
    }

    private static String messageOf(Throwable failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? "（无消息）" : message;
    }
}
