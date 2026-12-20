package com.shiyu.ai.knowledge.implementation.persistence.repository;

import com.mybatisflex.core.constant.SqlOperator;
import com.mybatisflex.core.query.QueryCondition;
import com.mybatisflex.core.query.QueryMethods;
import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRepository;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDO;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeMapper;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 知识点仓储实现：查询限定租户与 del_flag=0（列表类另加 status=1），提供编码/名称检索、分页计数、增删改与默认空间回填。
 */
@Component
public class KnowledgeRepositoryImpl implements KnowledgeRepository {
    /**
     * 知识点映射器。
     */
    @Resource private KnowledgeMapper knowledgeMapper;

    @Override
    public KnowledgeBO findById(TenantId tenantId, Long id) {
        return convert(knowledgeMapper.selectOneByQuery(base(tenantId).eq(KnowledgeDO::getId, id)));
    }

    /**
     * 按租户与编码查询未删除知识点（不限 status 与空间）。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param code 知识点编码
     * @return 匹配知识点；不存在时返回 null
     */
    @Override
    public KnowledgeBO findByCode(TenantId tenantId, String code) {
        return convert(
                knowledgeMapper.selectOneByQuery(base(tenantId).eq(KnowledgeDO::getCode, code)));
    }

    /**
     * 查询该租户全部启用（status=1）且未删除知识点（无排序）。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @return 知识点列表；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeBO> findAll(TenantId tenantId) {
        return convertList(
                knowledgeMapper.selectListByQuery(base(tenantId).eq(KnowledgeDO::getStatus, 1)));
    }

    /**
     * 按名称模糊匹配该租户启用且未删除的知识点，按标识升序至多返回 topK 条。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param keyword 名称模糊匹配关键词
     * @param topK 最多返回条数
     * @return 匹配知识点；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeBO> searchByName(TenantId tenantId, String keyword, int topK) {
        return convertList(
                knowledgeMapper.selectListByQuery(
                        base(tenantId)
                                .eq(KnowledgeDO::getStatus, 1)
                                .like(KnowledgeDO::getName, keyword)
                                .orderBy(KnowledgeDO::getId, true)
                                .limit(0, topK)));
    }

    /**
     * 分页查询该租户启用且未删除的知识点，按标识升序；等价于无分类与关键词过滤的五参重载。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param offset 起始偏移
     * @param limit 本页最多条数
     * @return 本页知识点；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeBO> page(TenantId tenantId, int offset, int limit) {
        return page(tenantId, offset, limit, null, null);
    }

    /**
     * 分页查询该租户启用且未删除的知识点：category 非空时精确过滤分类，keyword 非空时名称模糊匹配；按标识升序以 offset/limit 截取。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param offset 起始偏移
     * @param limit 本页最多条数
     * @param category 分类过滤，为 null 或空白时不过滤
     * @param keyword 名称关键词，为 null 或空白时不过滤
     * @return 本页知识点；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeBO> page(
            TenantId tenantId, int offset, int limit, String category, String keyword) {
        QueryWrapper query = base(tenantId).eq(KnowledgeDO::getStatus, 1);
        if (category != null && !category.isBlank()) query.eq(KnowledgeDO::getCategory, category);
        if (keyword != null && !keyword.isBlank()) query.like(KnowledgeDO::getName, keyword);
        return convertList(
                knowledgeMapper.selectListByQuery(
                        query.orderBy(KnowledgeDO::getId, true).limit(offset, limit)));
    }

    /**
     * 统计该租户启用且未删除的知识点总数。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @return 知识点总数
     */
    @Override
    public long count(TenantId tenantId) {
        return count(tenantId, null, null);
    }

    /**
     * 按可选条件统计该租户启用且未删除的知识点：category 非空时精确过滤分类，keyword 非空时名称模糊匹配。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param category 分类过滤，为 null 或空白时不过滤
     * @param keyword 名称关键词，为 null 或空白时不过滤
     * @return 满足条件的知识点总数
     */
    @Override
    public long count(TenantId tenantId, String category, String keyword) {
        QueryWrapper query = base(tenantId).eq(KnowledgeDO::getStatus, 1);
        if (category != null && !category.isBlank()) query.eq(KnowledgeDO::getCategory, category);
        if (keyword != null && !keyword.isBlank()) query.like(KnowledgeDO::getName, keyword);
        return knowledgeMapper.selectCountByQuery(query);
    }

    /**
     * 插入知识点：将租户标识写入 BO 与 DO，插入后把自增标识回填到 bo。
     *
     * @param tenantId 知识点所属租户标识
     * @param bo 待插入知识点，id 由数据库生成后回填
     * @return 插入影响行数
     */
    @Override
    public int insert(TenantId tenantId, KnowledgeBO bo) {
        bo.setTenantId(tenantId.value());
        KnowledgeDO data = MapstructUtils.convert(bo, KnowledgeDO.class);
        data.setTenantId(tenantId.value());
        int rows = knowledgeMapper.insert(data);
        bo.setId(data.getId());
        return rows;
    }

    /**
     * 按租户与知识点标识更新未删除知识点；先校验 bo 的租户与 tenantId 一致且记录存在。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param bo 待更新知识点，其 tenantId 必须与 tenantId 一致
     * @return 更新影响行数；记录不存在时返回 0
     */
    @Override
    public int update(TenantId tenantId, KnowledgeBO bo) {
        requireTenant(tenantId, bo.getTenantId());
        QueryWrapper scope = base(tenantId).eq(KnowledgeDO::getId, bo.getId());
        if (knowledgeMapper.selectOneByQuery(scope) == null) return 0;
        KnowledgeDO data = MapstructUtils.convert(bo, KnowledgeDO.class);
        data.setTenantId(tenantId.value());
        return knowledgeMapper.updateByQuery(data, scope);
    }

    /**
     * 删除该租户下指定标识的未删除知识点。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param id 知识点标识
     * @return 删除影响行数；不存在时返回 0
     */
    @Override
    public int deleteById(TenantId tenantId, Long id) {
        return knowledgeMapper.deleteByQuery(base(tenantId).eq(KnowledgeDO::getId, id));
    }

    /**
     * 判断该租户下是否存在该编码的未删除知识点（不限 status 与空间）。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param code 知识点编码
     * @return 存在时返回 true，否则返回 false
     */
    @Override
    public boolean existsByCode(TenantId tenantId, String code) {
        return findByCode(tenantId, code) != null;
    }

    /**
     * 判断该租户指定空间下是否存在该编码的未删除知识点。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @param code 知识点编码
     * @return 存在时返回 true，否则返回 false
     */
    @Override
    public boolean existsBySpaceAndCode(TenantId tenantId, Long spaceId, String code) {
        return knowledgeMapper.selectCountByQuery(
                        base(tenantId)
                                .eq(KnowledgeDO::getSpaceId, spaceId)
                                .eq(KnowledgeDO::getCode, code))
                > 0;
    }

    /**
     * 在指定空间内按名称或描述大小写不敏感模糊匹配启用且未删除的知识点，按标识升序至多返回 limit 条；关键词空白或 limit 小于 1 时直接返回空列表。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @param keyword 名称或描述匹配关键词，空白时返回空列表
     * @param limit 最多返回条数，小于 1 时返回空列表
     * @return 匹配知识点；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeBO> searchBySpaceAndKeyword(
            TenantId tenantId, Long spaceId, String keyword, int limit) {
        if (keyword == null || keyword.isBlank() || limit < 1) return List.of();
        // 大小写不敏感：原内存过滤是 lower-case 比较，数据库层 LIKE 在 PostgreSQL/H2 下是大小写敏感的，
        // 直接用 LIKE 会丢掉大小写不一致的匹配；用 LOWER() 两边统一小写，与原行为一致。
        String pattern = "%" + keyword.toLowerCase() + "%";
        return convertList(
                knowledgeMapper.selectListByQuery(
                        base(tenantId)
                                .eq(KnowledgeDO::getSpaceId, spaceId)
                                .eq(KnowledgeDO::getStatus, 1)
                                .and(
                                        QueryCondition.create(
                                                        QueryMethods.lower(
                                                                KnowledgeDO::getName),
                                                        SqlOperator.LIKE,
                                                        pattern)
                                                .or(
                                                        QueryCondition.create(
                                                                QueryMethods.lower(
                                                                        KnowledgeDO::getDescription),
                                                                SqlOperator.LIKE,
                                                                pattern)))
                                .orderBy(KnowledgeDO::getId, true)
                                .limit(0, limit)));
    }

    /**
     * 查询该租户指定空间下全部启用且未删除的知识点（无排序）。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @return 知识点列表；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeBO> findBySpace(TenantId tenantId, Long spaceId) {
        return convertList(
                knowledgeMapper.selectListByQuery(
                        base(tenantId)
                                .eq(KnowledgeDO::getSpaceId, spaceId)
                                .eq(KnowledgeDO::getStatus, 1)));
    }

    /**
     * 按空间分页查询启用且未删除的知识点：keyword 非空时名称模糊匹配，category 非空时精确过滤分类；按标识倒序。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param keyword 名称关键词，为 null 或空白时不过滤
     * @param category 分类过滤，为 null 或空白时不过滤
     * @return 当前页知识点列表与满足条件的总条数
     */
    @Override
    public PageData<KnowledgeBO> pageBySpace(
            TenantId tenantId,
            Long spaceId,
            int pageNum,
            int pageSize,
            String keyword,
            String category) {
        QueryWrapper query =
                base(tenantId).eq(KnowledgeDO::getSpaceId, spaceId).eq(KnowledgeDO::getStatus, 1);
        if (keyword != null && !keyword.isBlank()) query.like(KnowledgeDO::getName, keyword);
        if (category != null && !category.isBlank()) query.eq(KnowledgeDO::getCategory, category);
        var page =
                knowledgeMapper.paginate(
                        pageNum, pageSize, query.orderBy(KnowledgeDO::getId, false));
        return new PageData<>(convertList(page.getRecords()), page.getTotalRow());
    }

    /**
     * 删除该租户指定空间下该标识的未删除知识点。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param id 知识点标识
     * @param spaceId 知识空间标识
     * @return 删除影响行数；不存在或空间不符时返回 0
     */
    @Override
    public int deleteByIdAndSpace(TenantId tenantId, Long id, Long spaceId) {
        return knowledgeMapper.deleteByQuery(
                base(tenantId).eq(KnowledgeDO::getId, id).eq(KnowledgeDO::getSpaceId, spaceId));
    }

    /**
     * 为该租户 space_id 为空的未删除知识点逐条回填默认空间。
     *
     * @param tenantId 知识点所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 要回填的默认知识空间标识
     */
    @Override
    public void assignDefaultSpace(TenantId tenantId, Long spaceId) {
        List<KnowledgeDO> records =
                knowledgeMapper.selectListByQuery(base(tenantId).isNull(KnowledgeDO::getSpaceId));
        for (KnowledgeDO record : records) {
            record.setSpaceId(spaceId);
            knowledgeMapper.update(record);
        }
    }

    private QueryWrapper base(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId must not be null");
        TenantScope.requireMatches(tenantId);
        return QueryWrapper.create()
                .eq(KnowledgeDO::getTenantId, tenantId.value())
                .eq(KnowledgeDO::getDelFlag, 0);
    }

    private void requireTenant(TenantId tenantId, Long resourceTenantId) {
        TenantScope.requireMatches(tenantId);
        if (resourceTenantId == null || tenantId.value() != resourceTenantId) {
            throw new IllegalArgumentException("knowledge tenant does not match actor tenant");
        }
    }

    private KnowledgeBO convert(KnowledgeDO data) {
        return data == null ? null : MapstructUtils.convert(data, KnowledgeBO.class);
    }

    private List<KnowledgeBO> convertList(List<KnowledgeDO> data) {
        return MapstructUtils.convert(data, KnowledgeBO.class);
    }
}
