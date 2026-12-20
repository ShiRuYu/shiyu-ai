package com.shiyu.ai.model.implementation.persistence;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.model.contract.api.ModelCatalogPort;
import com.shiyu.ai.model.implementation.persistence.mapper.AiModelMapper;
import com.shiyu.ai.model.implementation.persistence.mapper.AiPlatformMapper;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

/**
 * 模型目录计数端口的持久化实现：直接查平台/模型表统计启用条目，
 * 供目录概览使用，不经 ModelManager 的运行时注册表。
 */
@Component
@RequiredArgsConstructor
public class ModelCatalogAdapter implements ModelCatalogPort {
    /**
     * AI 平台表 Mapper。
     */
    private final AiPlatformMapper platformMapper;
    /**
     * AI 模型表 Mapper。
     */
    private final AiModelMapper modelMapper;

    /**
     * 统计启用且未删除的平台数（status=1 且 del_flag=0）。
     *
     * @return 启用平台数量
     */
    @Override
    public long countEnabledPlatforms() {
        return platformMapper.selectCountByQuery(
                QueryWrapper.create().eq("status", 1).eq("del_flag", 0));
    }

    /**
     * 统计启用且未删除的模型数（status=1 且 del_flag=0）。
     *
     * @return 启用模型数量
     */
    @Override
    public long countEnabledModels() {
        return modelMapper.selectCountByQuery(
                QueryWrapper.create().eq("status", 1).eq("del_flag", 0));
    }
}
