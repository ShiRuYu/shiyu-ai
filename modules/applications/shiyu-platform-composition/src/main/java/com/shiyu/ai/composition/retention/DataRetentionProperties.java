package com.shiyu.ai.composition.retention;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 数据保留配置（shiyu.retention.data）：定时清理开关与四类数据的保留天数——执行记录 30 天、
 * 审计 180 天、用量 365 天、已终结任务 30 天，均为默认值。
 */
@Data
@Component
@ConfigurationProperties(prefix = "shiyu.retention.data")
public class DataRetentionProperties {

    /**
     * 是否启用定时数据清理；关闭后 DataRetentionService 直接跳过。
     */
    private boolean enabled = true;
    /**
     * 执行类记录（节点执行、检查点、时间线、执行）保留天数。
     */
    private int executionDays = 30;
    /**
     * 审计日志（观测与知识库）保留天数。
     */
    private int auditDays = 180;
    /**
     * 治理用量记录保留天数。
     */
    private int usageDays = 365;
    /**
     * 已终结知识摄取任务保留天数；未终结任务不删。
     */
    private int taskDays = 30;
    /**
     * 单批删除行数上限：每批一个独立事务提交，避免单事务无界删除长占连接与行锁。
     */
    private int batchSize = 1000;
    /**
     * 单表单轮最多删除批数：积压再多也给调度线程留出间隙，剩余过期行下一轮继续删。
     */
    private int maxBatchesPerTable = 100;
}
