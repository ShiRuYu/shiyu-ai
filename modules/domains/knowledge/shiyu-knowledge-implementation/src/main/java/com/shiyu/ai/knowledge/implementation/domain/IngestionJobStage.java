package com.shiyu.ai.knowledge.implementation.domain;

import lombok.Getter;

import java.util.Locale;

/**
 * 知识摄取/索引重建任务阶段，持久化与 API 均使用枚举名作为编码。
 *
 * <p>取值来自生产代码与种子数据的实际写入：摄取流水线（QUEUED/STARTING/PARSING/READING/EMBEDDING）、
 * 索引重建与空间租约（BUILDING/LEASED_BUILD/ACTIVATING/WAITING_FOR_SPACE_LEASE/IDLE）、
 * 终态与恢复（COMPLETED/FAILED/RETRY_WAIT/RECOVERED/SUPERSEDED/CANCELLED），
 * INDEXED 为演示种子数据的存量阶段值。
 */
@Getter
public enum IngestionJobStage {
    QUEUED("排队中"),
    STARTING("启动中"),
    PARSING("解析中"),
    READING("读取中"),
    EMBEDDING("向量化中"),
    BUILDING("构建索引中"),
    LEASED_BUILD("持租约构建中"),
    ACTIVATING("激活索引中"),
    WAITING_FOR_SPACE_LEASE("等待空间租约"),
    IDLE("空闲"),
    COMPLETED("已完成"),
    FAILED("已失败"),
    RETRY_WAIT("等待重试"),
    RECOVERED("已恢复待重试"),
    SUPERSEDED("已被取代"),
    CANCELLED("已取消"),
    INDEXED("已索引");

    /**
     * label 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final String label;

    IngestionJobStage(String label) {
        this.label = label;
    }

    /**
     * 返回持久化与 API 使用的任务阶段编码。
     *
     * @return 枚举名编码
     */
    public String code() {
        return name();
    }

    /**
     * 按编码解析任务阶段，忽略大小写与首尾空白。
     *
     * @param code 任务阶段编码
     * @return 对应枚举；编码为空时返回 null，未知编码抛 {@link IllegalArgumentException}
     */
    public static IngestionJobStage fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        for (IngestionJobStage stage : values()) {
            if (stage.name().equals(normalized)) {
                return stage;
            }
        }
        throw new IllegalArgumentException("未知任务阶段: " + code);
    }
}
