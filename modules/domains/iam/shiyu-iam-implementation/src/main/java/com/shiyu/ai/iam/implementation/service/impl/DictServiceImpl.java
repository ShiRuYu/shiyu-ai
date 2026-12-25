package com.shiyu.ai.iam.implementation.service.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.cache.CacheFactory;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.iam.implementation.domain.model.DictBO;
import com.shiyu.ai.iam.implementation.port.repository.DictRepository;
import com.shiyu.ai.iam.implementation.request.DictRequest;
import com.shiyu.ai.iam.implementation.service.DictService;
import com.shiyu.ai.iam.implementation.service.convert.DictConverter;
import com.shiyu.ai.iam.implementation.vo.DictVO;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 租户字典项维护与按类型查询：全部操作限定在操作主体所在租户；
 * 按租户加字典类型做本地缓存（上限 500 条、写入后 10 分钟过期），增删改后失效对应类型的缓存。
 */
@Slf4j
@Service
public class DictServiceImpl implements DictService {
    /**
     * 分页查询当前租户的字典项。
     *
     * @param actor 当前操作主体，决定查询的租户，须带有效租户
     * @param n 页码
     * @param s 每页条数
     * @return total 为总条数，items 为当前页字典项
     */
    @Override
    public PageData<DictVO> pageView(ActorContext actor, Number n, Number s) {
        actor = requireActor(actor);
        var p = getAll(actor, n, s);
        return new PageData<>(DictConverter.INSTANCE.toVOList(p.getItems()), p.getTotal());
    }

    /**
     * 按字典类型查询当前租户的字典项，优先命中本地缓存，未命中查库后回填。
     *
     * @param actor 当前操作主体，决定查询的租户
     * @param type 字典类型
     * @return 该类型的字典项集合
     */
    @Override
    public List<DictVO> byTypeView(ActorContext actor, String type) {
        actor = requireActor(actor);
        return DictConverter.INSTANCE.toVOList(getByDictType(actor, type));
    }

    /**
     * 在当前租户新建字典项，归属租户以操作主体为准，落库后失效该类型的缓存。
     *
     * @param actor 当前操作主体，决定新建字典项的归属租户
     * @param r 字典类型、标签、值、排序、样式、默认标记与状态等字段
     * @return 创建后的字典项
     */
    @Override
    public DictVO create(ActorContext actor, DictRequest r) {
        return DictConverter.INSTANCE.toVO(create(requireActor(actor), toBO(r)));
    }

    /**
     * 更新当前租户的字典项，保留其原归属租户，更新后同时失效旧、新字典类型的缓存。
     *
     * @param actor 当前操作主体，决定可更新的租户范围
     * @param id 待更新字典项标识
     * @param r 更新后的字典字段
     * @return 更新后的字典项；字典项不存在时为 null
     * @throws IllegalArgumentException 字典项属于其他租户时
     */
    @Override
    public DictVO update(ActorContext actor, Long id, DictRequest r) {
        DictBO b = toBO(r);
        b.setId(id);
        return DictConverter.INSTANCE.toVO(update(requireActor(actor), b));
    }

    private DictBO toBO(DictRequest r) {
        DictBO b = new DictBO();
        b.setDictType(r.getDictType());
        b.setDictLabel(r.getDictLabel());
        b.setDictValue(r.getDictValue());
        b.setDictSort(r.getDictSort());
        b.setCssClass(r.getCssClass());
        b.setListClass(r.getListClass());
        b.setIsDefault(r.getIsDefault());
        b.setRemark(r.getRemark());
        b.setStatus(r.getStatus());
        return b;
    }

    /**
     * 字典仓储，查字典类型与字典项。
     */
    private final DictRepository dictRepository;

    /**
     * 按字典类型缓存的字典项列表，字典变更时失效。
     */
    private final Cache<String, List<DictBO>> dictTypeCache;

    /**
     * 注入字典仓储并构建按类型查询的本地缓存。
     *
     * @param dictRepository 字典项仓储
     */
    public DictServiceImpl(DictRepository dictRepository) {
        this.dictRepository = dictRepository;
        this.dictTypeCache =
                CacheFactory.newCache(
                        "iam.dict",
                        builder ->
                                builder.maximumSize(500)
                                        .expireAfterWrite(10, TimeUnit.MINUTES));
    }

    private PageData<DictBO> getAll(ActorContext actor, Number pageNo, Number pageSize) {
        return dictRepository.selectPage(
                actor.tenantId(),
                PageQuery.normalizePageNumOrNull(pageNo),
                PageQuery.normalizePageSizeOrNull(pageSize));
    }

    private DictBO getById(ActorContext actor, Long id) {
        return dictRepository.selectById(actor.tenantId(), id);
    }

    private List<DictBO> getByDictType(ActorContext actor, String dictType) {
        String cacheKey = cacheKey(actor, dictType);
        List<DictBO> cached = dictTypeCache.getIfPresent(cacheKey);
        if (cached != null) {
            log.debug("瀛楀吀缂撳瓨鍛戒腑: {}", dictType);
            return cached;
        }
        List<DictBO> list = dictRepository.selectByDictType(actor.tenantId(), dictType);
        if (list != null) {
            dictTypeCache.put(cacheKey, list);
        }
        return list;
    }

    private DictBO create(ActorContext actor, DictBO dictBO) {
        Long targetTenantId = actor.tenantId().value();
        if (targetTenantId == null) {
            throw new IllegalArgumentException("目标租户不在当前租户可管理范围内");
        }
        dictBO.setTenantId(targetTenantId);
        DictBO created = dictRepository.create(dictBO);
        dictTypeCache.invalidate(cacheKey(actor, dictBO.getDictType()));
        return created;
    }

    private DictBO update(ActorContext actor, DictBO dictBO) {
        if (dictBO == null || dictBO.getId() == null) {
            return null;
        }
        DictBO existing = dictRepository.selectById(actor.tenantId(), dictBO.getId());
        if (existing == null) {
            return null;
        }
        Long targetTenantId = actor.tenantId().value();
        if (targetTenantId == null || !targetTenantId.equals(existing.getTenantId())) {
            throw new IllegalArgumentException("字典不属于目标租户或超出当前租户范围");
        }
        dictBO.setTenantId(existing.getTenantId());
        DictBO updated = dictRepository.update(dictBO);
        // 类型变更时旧类型缓存也要失效，否则旧类型列表最长残留到 10 分钟过期
        dictTypeCache.invalidate(cacheKey(actor, existing.getDictType()));
        dictTypeCache.invalidate(cacheKey(actor, dictBO.getDictType()));
        return updated;
    }

    /**
     * 删除当前租户的单个字典项并失效其类型的缓存；字典项不存在时静默无操作。
     *
     * @param actor 当前操作主体，决定可删除的租户范围
     * @param id 待删除字典项标识
     */
    @Override
    public void deleteById(ActorContext actor, Long id) {
        actor = requireActor(actor);
        DictBO existing = dictRepository.selectById(actor.tenantId(), id);
        if (existing != null) {
            dictRepository.deleteById(actor.tenantId(), id);
            dictTypeCache.invalidate(cacheKey(actor, existing.getDictType()));
        }
    }

    /**
     * 逐个删除当前租户的字典项并分别失效对应类型的缓存；不存在的标识跳过。
     *
     * @param actor 当前操作主体，决定可删除的租户范围
     * @param ids 待删除字典项标识集合，不可为 null
     */
    @Override
    public void deleteByIds(ActorContext actor, List<Long> ids) {
        actor = requireActor(actor);
        for (Long id : ids) {
            DictBO existing = dictRepository.selectById(actor.tenantId(), id);
            if (existing != null) {
                dictRepository.deleteById(actor.tenantId(), id);
                dictTypeCache.invalidate(cacheKey(actor, existing.getDictType()));
            }
        }
    }

    private String cacheKey(ActorContext actor, String dictType) {
        return "tenant:" + actor.tenantId().value() + ":" + dictType;
    }

    private ActorContext requireActor(ActorContext actor) {
        if (actor == null || actor.tenantId() == null || actor.tenantId().value() <= 0) {
            throw new IllegalArgumentException("actor tenant context is required");
        }
        return actor;
    }
}
