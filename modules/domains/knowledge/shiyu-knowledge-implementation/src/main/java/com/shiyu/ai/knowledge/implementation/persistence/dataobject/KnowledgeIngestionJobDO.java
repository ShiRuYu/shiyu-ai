package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * knowledge_ingestion_job 表映射：文档入库与索引重建任务，含 job_key/job_type、状态与阶段、进度、尝试次数、心跳及 lock_version 乐观锁。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("knowledge_ingestion_job")
@AutoMapper(target = KnowledgeIngestionJobBO.class, reverseConvertGenerate = true)
public class KnowledgeIngestionJobDO extends TenantEntity {

    /**
     * 主键标识，自增生成。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 任务唯一键，索引重建租约以此定位。
     */
    private String jobKey;
    /**
     * 任务类型编码。
     */
    private String jobType;
    /**
     * 所属知识空间标识。
     */
    private Long spaceId;
    /**
     * 入库文档标识，租约类任务可为空。
     */
    private Long documentId;
    /**
     * 所属文档版本标识。
     */
    private Long versionId;
    /**
     * 触发任务的用户标识。
     */
    private Long actorUserId;
    /**
     * 任务状态编码。
     */
    private String jobStatus;
    /**
     * 任务当前阶段编码。
     */
    private String stage;
    /**
     * 任务进度百分比。
     */
    private Integer progress;
    /**
     * 已尝试次数。
     */
    private Integer attempts;
    /**
     * 最大尝试次数。
     */
    private Integer maxAttempts;
    /**
     * 最近一次失败的错误信息。
     */
    private String errorMessage;
    /**
     * 任务检查点数据，索引重建租约中保存持有任务标识。
     */
    private String checkpointData;
    /**
     * 最近心跳时间。
     */
    private LocalDateTime heartbeatTime;
    /**
     * 开始执行时间。
     */
    private LocalDateTime startedTime;
    /**
     * 结束时间。
     */
    private LocalDateTime finishedTime;
    /**
     * 乐观锁版本，索引重建租约中兼作隔离版本。
     */
    private Long lockVersion;
}
