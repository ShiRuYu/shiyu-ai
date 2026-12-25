package com.shiyu.ai.model.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.model.implementation.domain.model.AiModelBO;
import com.shiyu.ai.model.implementation.persistence.dataobject.AiModelDO;
import com.shiyu.ai.model.implementation.persistence.mapper.AiModelMapper;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

/**
 * AI 模型仓储实现：以 QueryWrapper 拼租户与删除/状态条件查 model_ai_model，DO 与 BO 同名映射；分页先查总数再按偏移取页，清除默认标记逐条更新。
 */
@SuppressWarnings("unchecked")
@Component
public class AiModelRepositoryImpl
        implements com.shiyu.ai.model.implementation.domain.port.repository.AiModelRepository {

    /**
     * 模型表 Mapper（agent 数据源）。
     */
    @Resource private AiModelMapper aiModelMapper;

    public PageData<AiModelBO> selectPage(
            TenantId tenantId, Long platformId, Number pageNo, Number pageSize) {
        QueryWrapper countWrapper = new QueryWrapper();
        countWrapper.eq(AiModelDO::getTenantId, tenantId.value()).eq(AiModelDO::getDelFlag, 0);
        if (platformId != null) {
            countWrapper.eq(AiModelDO::getPlatformId, platformId);
        }
        long count = aiModelMapper.selectCountByQuery(countWrapper);

        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(AiModelDO::getTenantId, tenantId.value()).eq(AiModelDO::getDelFlag, 0);
        if (platformId != null) {
            queryWrapper.eq(AiModelDO::getPlatformId, platformId);
        }
        queryWrapper.orderBy(AiModelDO::getIsDefault, false);
        queryWrapper.orderBy(AiModelDO::getSort, true);
        if (pageNo != null && pageSize != null) {
            queryWrapper.limit(
                    (pageNo.longValue() - 1) * pageSize.longValue(), pageSize.longValue());
        }

        List<AiModelDO> list = aiModelMapper.selectListByQuery(queryWrapper);
        return new PageData<>(MapstructUtils.convert(list, AiModelBO.class), count);
    }

    public List<AiModelBO> selectByPlatformId(TenantId tenantId, Long platformId) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper
                .eq(AiModelDO::getTenantId, tenantId.value())
                .eq(AiModelDO::getPlatformId, platformId);
        queryWrapper.eq(AiModelDO::getDelFlag, 0);
        queryWrapper.eq(AiModelDO::getStatus, 1);
        queryWrapper.orderBy(AiModelDO::getIsDefault, false);
        queryWrapper.orderBy(AiModelDO::getSort, true);

        List<AiModelDO> list = aiModelMapper.selectListByQuery(queryWrapper);
        return MapstructUtils.convert(list, AiModelBO.class);
    }

    public AiModelBO selectById(TenantId tenantId, Long id) {
        AiModelDO modelDO =
                aiModelMapper.selectOneByQuery(
                        new QueryWrapper()
                                .eq(AiModelDO::getTenantId, tenantId.value())
                                .eq(AiModelDO::getId, id));
        return MapstructUtils.convert(modelDO, AiModelBO.class);
    }

    public AiModelBO selectDefaultByPlatformId(TenantId tenantId, Long platformId) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper
                .eq(AiModelDO::getTenantId, tenantId.value())
                .eq(AiModelDO::getPlatformId, platformId);
        queryWrapper.eq(AiModelDO::getIsDefault, "Y");
        queryWrapper.eq(AiModelDO::getDelFlag, 0);
        queryWrapper.eq(AiModelDO::getStatus, 1);
        AiModelDO modelDO = aiModelMapper.selectOneByQuery(queryWrapper);
        return MapstructUtils.convert(modelDO, AiModelBO.class);
    }

    public AiModelBO create(TenantId tenantId, AiModelBO bo) {
        AiModelDO modelDO = MapstructUtils.convert(bo, AiModelDO.class);
        modelDO.setTenantId(tenantId.value());
        aiModelMapper.insertSelective(modelDO);
        bo.setId(modelDO.getId());
        return bo;
    }

    public AiModelBO update(TenantId tenantId, AiModelBO bo) {
        AiModelDO modelDO = MapstructUtils.convert(bo, AiModelDO.class);
        modelDO.setTenantId(tenantId.value());
        aiModelMapper.updateByQuery(
                modelDO,
                new QueryWrapper()
                        .eq(AiModelDO::getTenantId, tenantId.value())
                        .eq(AiModelDO::getId, bo.getId()));
        return bo;
    }

    public void deleteById(TenantId tenantId, Long id) {
        aiModelMapper.deleteByQuery(
                new QueryWrapper()
                        .eq(AiModelDO::getTenantId, tenantId.value())
                        .eq(AiModelDO::getId, id));
    }

    public void deleteByIds(TenantId tenantId, List<Long> ids) {
        for (Long id : ids) {
            deleteById(tenantId, id);
        }
    }

    public List<IdNameOptionVO> selectOptions(TenantId tenantId, Long platformId) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(AiModelDO::getTenantId, tenantId.value()).eq(AiModelDO::getDelFlag, 0);
        queryWrapper.eq(AiModelDO::getStatus, 1);
        if (platformId != null) {
            queryWrapper.eq(AiModelDO::getPlatformId, platformId);
        }
        queryWrapper.orderBy(AiModelDO::getIsDefault, false);
        queryWrapper.orderBy(AiModelDO::getSort, true);
        queryWrapper.select(
                AiModelDO::getId,
                AiModelDO::getDisplayName,
                AiModelDO::getModelName,
                AiModelDO::getIsDefault);

        List<AiModelDO> list = aiModelMapper.selectListByQuery(queryWrapper);
        return list.stream()
                .map(
                        m ->
                                IdNameOptionVO.builder()
                                        .id(m.getId())
                                        .name(m.getDisplayName())
                                        .value(m.getModelName())
                                        .isDefault(m.getIsDefault())
                                        .build())
                .collect(Collectors.toList());
    }

    public void clearDefaultExcept(TenantId tenantId, Long platformId, Long excludeId) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper
                .eq(AiModelDO::getTenantId, tenantId.value())
                .eq(AiModelDO::getPlatformId, platformId);
        queryWrapper.eq(AiModelDO::getIsDefault, "Y");
        if (excludeId != null) {
            queryWrapper.ne(AiModelDO::getId, excludeId);
        }
        List<AiModelDO> list = aiModelMapper.selectListByQuery(queryWrapper);
        for (AiModelDO model : list) {
            model.setIsDefault("N");
            aiModelMapper.update(model);
        }
    }
}
