package com.shiyu.ai.memory.contract.api;

import com.shiyu.ai.memory.contract.model.IngestMemoryCommand;
import com.shiyu.ai.memory.contract.model.MemoryEvent;

/**
 * 记忆写入端口：把一条新事件交给记忆域落库并建图，调用方无需感知仓储、
 * 语义索引与整理队列。事件初始状态由命令中的确认策略与置信度决定
 * （直接生效或先落候选等待确认）。
 */
public interface MemoryIngestionPort {
    /**
     * 写入一条记忆事件：生成事件标识，按确认策略定初始状态，并与同主体
     * 相邻事件连时序边。语义索引与异步整理为尽力而为，失败不回滚已入库事件。
     *
     * @param command 待写入事件的租户、命名空间、主体、内容、发生时间、来源与确认策略
     * @return 已落库的事件，含生成的标识与初始状态
     */
    MemoryEvent ingest(IngestMemoryCommand command);
}
