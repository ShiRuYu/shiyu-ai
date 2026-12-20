package com.shiyu.ai.knowledge.implementation.infrastructure.task;

/**
 * 异步任务失败落库文案格式化：通用前缀后附失败阶段、根因异常类型与脱敏截断后的
 * 根因消息，使 job 表可直接定位死在哪一步、为什么；总长不超过 1000 字符
 * （ERROR_MESSAGE 列宽 2000）。任务 errorMessage 会经 JobView 对外透出，
 * 因此消息中的文件路径、URL 查询串与控制字符在落库前抹除。
 */
final class JobFailureMessage {

    /** 落库文案总长上限，列宽 2000，留足余量。 */
    private static final int MAX_LENGTH = 1000;

    /** 根因消息截断长度。 */
    private static final int MAX_CAUSE_LENGTH = 500;

    private JobFailureMessage() {}

    /**
     * 拼装落库失败文案。
     *
     * @param prefix 通用失败文案，如「文档处理失败，请稍后重试」
     * @param stage 失败前所处阶段，可为 null
     * @param failure 失败异常，取其根因类型与消息
     * @return 前缀 + [stage=..., error=类型: 消息]，总长不超过 1000
     */
    static String format(String prefix, Object stage, Throwable failure) {
        Throwable root = failure;
        while (root != null && root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        StringBuilder message = new StringBuilder(prefix).append(" [");
        if (stage != null) message.append("stage=").append(stage).append(", ");
        message.append("error=");
        if (root == null) {
            message.append("unknown");
        } else {
            message.append(root.getClass().getSimpleName());
            String causeMessage = sanitize(root.getMessage());
            if (!causeMessage.isBlank()) message.append(": ").append(causeMessage);
        }
        message.append(']');
        return message.length() <= MAX_LENGTH
                ? message.toString()
                : message.substring(0, MAX_LENGTH);
    }

    /** 抹除路径、URL 查询串与控制字符并截断，避免内部细节随 JobView 外泄。 */
    private static String sanitize(String raw) {
        if (raw == null) return "";
        String cleaned =
                raw.replaceAll("[\\p{Cntrl}]+", " ")
                        .replaceAll("(?i)(https?://[^\\s?#]+)\\?[^\\s]*", "$1?<redacted>")
                        .replaceAll("(?:[A-Za-z]:)?(?:/[^\\s/:]+){2,}", "<path>")
                        .replaceAll("(?:\\\\[^\\s\\\\]+){2,}", "<path>")
                        .trim();
        return cleaned.length() <= MAX_CAUSE_LENGTH
                ? cleaned
                : cleaned.substring(0, MAX_CAUSE_LENGTH) + "...";
    }
}
