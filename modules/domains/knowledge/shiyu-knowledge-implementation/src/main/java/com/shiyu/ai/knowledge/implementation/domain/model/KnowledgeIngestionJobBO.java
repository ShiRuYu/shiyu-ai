package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStage;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStatus;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 文档入库任务：一次解析—切片—向量化—建索引的异步作业记录，带阶段、进度、
 * 重试次数与领取锁版本，支持心跳续租、失败重试与断点恢复。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class KnowledgeIngestionJobBO extends TenantModel {
    /**
     * 入库任务主键。
     */
    private Long id;
    /**
     * 任务幂等键，同一入库请求重复提交时据此识别已有任务。
     */
    private String jobKey;
    /**
     * 任务类型编码，区分入库作业的种类。
     */
    private String jobType;
    /**
     * 任务所属知识空间标识。
     */
    private Long spaceId;
    /**
     * 任务处理的文档标识。
     */
    private Long documentId;
    /**
     * 任务处理的文档版本标识。
     */
    private Long versionId;

    /** 调用方用户标识。 */
    private Long actorUserId;

    /**
     * 任务状态：待执行、运行中、已成功、已失败或已取消。
     */
    private IngestionJobStatus jobStatus;
    /**
     * 任务当前阶段，如排队、解析、向量化、构建索引、激活索引、等待重试等。
     */
    private IngestionJobStage stage;
    /**
     * 任务进度百分比。
     */
    private Integer progress;
    /**
     * 已尝试执行次数。
     */
    private Integer attempts;
    /**
     * 最大尝试次数，达到后不再重试。
     */
    private Integer maxAttempts;
    /**
     * 最近一次失败的错误信息，未失败时为空。
     */
    private String errorMessage;
    /**
     * 断点恢复所需的检查点数据文本。
     */
    private String checkpointData;
    /**
     * 执行者最近一次心跳时间，用于判断任务是否失联可被重新领取。
     */
    private LocalDateTime heartbeatTime;
    /**
     * 任务开始执行时间，未开始时为空。
     */
    private LocalDateTime startedTime;
    /**
     * 任务结束时间，未结束时为空。
     */
    private LocalDateTime finishedTime;
    /**
     * 领取锁版本，每次领取递增，写入切片时校验凭据仍有效。
     */
    private Long lockVersion;
}
