package com.shiyu.ai.iam.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.implementation.domain.model.DictBO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.DictDO;
import com.shiyu.ai.iam.implementation.persistence.mapper.DictMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 字典仓储实现：经 DictMapper 按租户过滤字典项，提供分页与全量查询、按 ID 与按 dictType 查询、
 * 新增/更新/按 ID（集合）删除，DO 与 DictBO 互转后返回；租户上下文必填，缺失直接抛 IllegalArgumentException。
 */
@Component
public class DictRepositoryImpl
        implements com.shiyu.ai.iam.implementation.port.repository.DictRepository {

    /**
     * 字典表 MyBatis 映射器。
     */
    @Resource private DictMapper dictMapper;

    /** 分页查询字典列表 */
    public PageData<DictBO> selectPage(TenantId tenantId, Number pageNo, Number pageSize) {
        QueryWrapper countWrapper = new QueryWrapper();
        countWrapper.eq(DictDO::getDelFlag, 0);
        addTenantFilter(countWrapper, tenantId);
        long count = dictMapper.selectCountByQuery(countWrapper);

        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(DictDO::getDelFlag, 0);
        addTenantFilter(queryWrapper, tenantId);
        queryWrapper.orderBy(DictDO::getDictType, true);
        queryWrapper.orderBy(DictDO::getDictSort, true);
        if (pageNo != null && pageSize != null) {
            queryWrapper.limit(
                    (pageNo.longValue() - 1) * pageSize.longValue(), pageSize.longValue());
        }

        List<DictDO> dictList = dictMapper.selectListByQuery(queryWrapper);

        return new PageData<>(MapstructUtils.convert(dictList, DictBO.class), count);
    }

    /** 查询所有字典列表 */
    public List<DictBO> selectAll(TenantId tenantId) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(DictDO::getDelFlag, 0);
        addTenantFilter(queryWrapper, tenantId);
        queryWrapper.orderBy(DictDO::getDictType, true);
        queryWrapper.orderBy(DictDO::getDictSort, true);

        List<DictDO> dictList = dictMapper.selectListByQuery(queryWrapper);
        return MapstructUtils.convert(dictList, DictBO.class);
    }

    /** 根据ID查询字典 */
    public DictBO selectById(TenantId tenantId, Long id) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(DictDO::getId, id);
        addTenantFilter(queryWrapper, tenantId);
        DictDO dictDO = dictMapper.selectOneByQuery(queryWrapper);
        return MapstructUtils.convert(dictDO, DictBO.class);
    }

    /** 根据字典类型查询字典列表 */
    public List<DictBO> selectByDictType(TenantId tenantId, String dictType) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(DictDO::getDictType, dictType);
        queryWrapper.eq(DictDO::getDelFlag, 0);
        addTenantFilter(queryWrapper, tenantId);
        queryWrapper.orderBy(DictDO::getDictSort, true);

        List<DictDO> dictList = dictMapper.selectListByQuery(queryWrapper);
        return MapstructUtils.convert(dictList, DictBO.class);
    }

    /** 创建字典 */
    public DictBO create(DictBO dictBO) {
        // tenant_id 必须由 DictService 显式设置。
        DictDO dictDO = MapstructUtils.convert(dictBO, DictDO.class);

        // 使用 insertSelective 忽略 null 值，让数据库 DEFAULT 生效
        dictMapper.insertSelective(dictDO);
        dictBO.setId(dictDO.getId());
        return dictBO;
    }

    /** 更新字典 */
    public DictBO update(DictBO dictBO) {
        if (dictBO == null || dictBO.getId() == null) {
            return null;
        }
        DictDO dictDO = MapstructUtils.convert(dictBO, DictDO.class);
        // Service 已校验并固定 tenant_id；MyBatis-Flex 仍负责可见租户范围过滤。
        dictMapper.update(dictDO);
        return dictBO;
    }

    /** 删除字典 */
    public void deleteById(TenantId tenantId, Long id) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(DictDO::getId, id);
        addTenantFilter(queryWrapper, tenantId);
        dictMapper.deleteByQuery(queryWrapper);
    }

    /** 批量删除字典 */
    public void deleteByIds(TenantId tenantId, List<Long> ids) {
        for (Long id : ids) {
            deleteById(tenantId, id);
        }
    }

    private void addTenantFilter(QueryWrapper queryWrapper, TenantId tenantId) {
        if (tenantId == null || tenantId.value() <= 0) {
            throw new IllegalArgumentException("tenant context is required");
        }
        queryWrapper.eq(DictDO::getTenantId, tenantId.value());
    }
}
