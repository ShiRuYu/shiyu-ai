package com.shiyu.ai.knowledge.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.knowledge.implementation.domain.DocumentLifecycleStatus;
import com.shiyu.ai.knowledge.implementation.domain.DocumentParseStatus;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRepository;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDocRelationDO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDocumentDO;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeDocRelationMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeDocumentMapper;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 知识文档仓储实现：查询均限定租户与 del_flag=0，提供文档增删改、关键词/知识点/空间/校验和查询、空间内分页与默认空间回填。
 */
@Component
public class KnowledgeDocumentRepositoryImpl implements KnowledgeDocumentRepository {
    /**
     * 知识文档映射器。
     */
    @Resource private KnowledgeDocumentMapper knowledgeDocumentMapper;

    /**
     * 文档-知识点关联映射器。
     */
    @Resource private KnowledgeDocRelationMapper knowledgeDocRelationMapper;

    @Override
    public KnowledgeDocumentBO selectById(TenantId tenantId, Long id) {
        return convert(
                knowledgeDocumentMapper.selectOneByQuery(
                        base(tenantId).eq(KnowledgeDocumentDO::getId, id)));
    }

    /**
     * 查询该租户全部未删除文档（不限空间与状态，无排序）。
     *
     * @param tenantId 文档所属租户标识，为 null 时抛 IllegalArgumentException
     * @return 文档列表；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeDocumentBO> selectAll(TenantId tenantId) {
        return convertList(knowledgeDocumentMapper.selectListByQuery(base(tenantId)));
    }

    /**
     * 插入文档：将租户标识写入 BO 与 DO，插入后把自增标识回填到 bo。
     *
     * @param tenantId 文档所属租户标识
     * @param bo 待插入文档，id 由数据库生成后回填
     * @return 插入影响行数
     */
    @Override
    public int insert(TenantId tenantId, KnowledgeDocumentBO bo) {
        bo.setTenantId(tenantId.value());
        KnowledgeDocumentDO data = MapstructUtils.convert(bo, KnowledgeDocumentDO.class);
        data.setTenantId(tenantId.value());
        int rows = knowledgeDocumentMapper.insert(data);
        bo.setId(data.getId());
        return rows;
    }

    /**
     * 按租户与文档标识更新未删除文档；先校验 bo 的租户与 tenantId 一致且记录存在。
     *
     * @param tenantId 文档所属租户标识，为 null 时抛 IllegalArgumentException
     * @param bo 待更新文档，其 tenantId 必须与 tenantId 一致
     * @return 更新影响行数；记录不存在时返回 0
     */
    @Override
    public int update(TenantId tenantId, KnowledgeDocumentBO bo) {
        requireTenant(tenantId, bo.getTenantId());
        QueryWrapper scope = base(tenantId).eq(KnowledgeDocumentDO::getId, bo.getId());
        if (knowledgeDocumentMapper.selectOneByQuery(scope) == null) return 0;
        KnowledgeDocumentDO data = MapstructUtils.convert(bo, KnowledgeDocumentDO.class);
        data.setTenantId(tenantId.value());
        return knowledgeDocumentMapper.updateByQuery(data, scope);
    }

    /**
     * 删除该租户下指定标识的未删除文档。
     *
     * @param tenantId 文档所属租户标识，为 null 时抛 IllegalArgumentException
     * @param id 文档标识
     * @return 删除影响行数；不存在时返回 0
     */
    @Override
    public int deleteById(TenantId tenantId, Long id) {
        return knowledgeDocumentMapper.deleteByQuery(
                base(tenantId).eq(KnowledgeDocumentDO::getId, id));
    }

    /**
     * 在该租户全部未删除文档中内存过滤标题或正文包含关键词者，截取前 topK 条（无排序）。
     *
     * @param tenantId 文档所属租户标识，为 null 时抛 IllegalArgumentException
     * @param keyword 标题/正文包含匹配的关键词
     * @param topK 最多返回条数
     * @return 匹配文档；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeDocumentBO> searchByKeyword(TenantId tenantId, String keyword, int topK) {
        return selectAll(tenantId).stream()
                .filter(
                        d ->
                                (d.getTitle() != null && d.getTitle().contains(keyword))
                                        || (d.getContent() != null
                                                && d.getContent().contains(keyword)))
                .limit(topK)
                .toList();
    }

    /**
     * 经 knowledge_doc_relation 查关联到该知识点的文档，再按租户与未删除标记过滤文档本身（不限空间）。
     *
     * @param tenantId 文档所属租户标识，为 null 时抛 IllegalArgumentException
     * @param knowledgeId 知识点标识
     * @return 关联文档；无关联时返回空列表
     */
    @Override
    public List<KnowledgeDocumentBO> selectByKnowledgeId(TenantId tenantId, Long knowledgeId) {
        List<Long> docIds =
                knowledgeDocRelationMapper
                        .selectListByQuery(
                                relationBase(tenantId)
                                        .eq(KnowledgeDocRelationDO::getKnowledgeId, knowledgeId))
                        .stream()
                        .map(KnowledgeDocRelationDO::getDocId)
                        .toList();
        if (docIds.isEmpty()) return List.of();
        return convertList(
                knowledgeDocumentMapper.selectListByQuery(
                        base(tenantId).in(KnowledgeDocumentDO::getId, docIds)));
    }

    /**
     * 经 knowledge_doc_relation 查指定空间内关联到该知识点的文档，关联与文档均限定租户、空间与未删除标记。
     *
     * @param tenantId 文档所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @param knowledgeId 知识点标识
     * @return 关联文档；无关联时返回空列表
     */
    @Override
    public List<KnowledgeDocumentBO> selectByKnowledgeId(
            TenantId tenantId, Long spaceId, Long knowledgeId) {
        List<Long> docIds =
                knowledgeDocRelationMapper
                        .selectListByQuery(
                                relationBase(tenantId)
                                        .eq(KnowledgeDocRelationDO::getSpaceId, spaceId)
                                        .eq(KnowledgeDocRelationDO::getKnowledgeId, knowledgeId))
                        .stream()
                        .map(KnowledgeDocRelationDO::getDocId)
                        .toList();
        if (docIds.isEmpty()) return List.of();
        return convertList(
                knowledgeDocumentMapper.selectListByQuery(
                        base(tenantId)
                                .eq(KnowledgeDocumentDO::getSpaceId, spaceId)
                                .in(KnowledgeDocumentDO::getId, docIds)));
    }

    /**
     * 按空间分页查询未删除的知识文档：基础条件为租户与未删除标记，再叠加空间限定，
     * 关键词对标题做模糊匹配，生命周期与解析状态以枚举 code 精确匹配，
     * 三个过滤条件均为可选（null 或空白时不拼入查询）；结果按文档标识倒序分页。
     *
     * @param tenantId 租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识，只返回该空间下的文档
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param keyword 标题关键词，为 null 或空白时不过滤
     * @param lifecycleStatus 生命周期状态过滤，为 null 时不过滤
     * @param parseStatus 解析状态过滤，为 null 时不过滤
     * @return 当前页文档列表与满足条件的总条数
     */
    @Override
    public PageData<KnowledgeDocumentBO> pageBySpace(
            TenantId tenantId,
            Long spaceId,
            int pageNum,
            int pageSize,
            String keyword,
            DocumentLifecycleStatus lifecycleStatus,
            DocumentParseStatus parseStatus) {
        QueryWrapper query = base(tenantId).eq(KnowledgeDocumentDO::getSpaceId, spaceId);
        if (keyword != null && !keyword.isBlank())
            query.like(KnowledgeDocumentDO::getTitle, keyword);
        if (lifecycleStatus != null)
            query.eq(KnowledgeDocumentDO::getLifecycleStatus, lifecycleStatus.code());
        if (parseStatus != null)
            query.eq(KnowledgeDocumentDO::getParseStatus, parseStatus.code());
        var page =
                knowledgeDocumentMapper.paginate(
                        pageNum, pageSize, query.orderBy(KnowledgeDocumentDO::getId, false));
        return new PageData<>(convertList(page.getRecords()), page.getTotalRow());
    }

    /**
     * 查询该租户指定空间内校验和匹配的未删除文档，至多取一条。
     *
     * @param tenantId 文档所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @param checksum 文档内容校验和
     * @return 匹配文档；不存在时返回 null
     */
    @Override
    public KnowledgeDocumentBO findBySpaceAndChecksum(
            TenantId tenantId, Long spaceId, String checksum) {
        return convert(
                knowledgeDocumentMapper.selectOneByQuery(
                        base(tenantId)
                                .eq(KnowledgeDocumentDO::getSpaceId, spaceId)
                                .eq(KnowledgeDocumentDO::getChecksum, checksum)
                                .limit(1)));
    }

    /**
     * 查询该租户指定空间下全部未删除文档，按文档标识升序。
     *
     * @param tenantId 文档所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @return 文档列表；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeDocumentBO> findBySpace(TenantId tenantId, Long spaceId) {
        return convertList(
                knowledgeDocumentMapper.selectListByQuery(
                        base(tenantId)
                                .eq(KnowledgeDocumentDO::getSpaceId, spaceId)
                                .orderBy(KnowledgeDocumentDO::getId, true)));
    }

    /**
     * 为该租户 space_id 为空的未删除文档回填默认空间，并为缺失的生命周期/解析状态补 PUBLISHED/READY。
     *
     * @param tenantId 文档所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 要回填的默认知识空间标识
     */
    @Override
    public void assignDefaultSpace(TenantId tenantId, Long spaceId) {
        List<KnowledgeDocumentDO> records =
                knowledgeDocumentMapper.selectListByQuery(
                        base(tenantId).isNull(KnowledgeDocumentDO::getSpaceId));
        for (KnowledgeDocumentDO record : records) {
            record.setSpaceId(spaceId);
            if (record.getLifecycleStatus() == null)
                record.setLifecycleStatus(DocumentLifecycleStatus.PUBLISHED.code());
            if (record.getParseStatus() == null)
                record.setParseStatus(DocumentParseStatus.READY.code());
            knowledgeDocumentMapper.update(record);
        }
    }

    private QueryWrapper base(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId must not be null");
        return QueryWrapper.create()
                .eq(KnowledgeDocumentDO::getTenantId, tenantId.value())
                .eq(KnowledgeDocumentDO::getDelFlag, 0);
    }

    private QueryWrapper relationBase(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId must not be null");
        return QueryWrapper.create()
                .eq(KnowledgeDocRelationDO::getTenantId, tenantId.value())
                .eq(KnowledgeDocRelationDO::getDelFlag, 0);
    }

    private void requireTenant(TenantId tenantId, Long resourceTenantId) {
        TenantScope.requireMatches(tenantId);
        if (resourceTenantId == null || tenantId.value() != resourceTenantId) {
            throw new IllegalArgumentException("document tenant does not match actor tenant");
        }
    }

    private KnowledgeDocumentBO convert(KnowledgeDocumentDO data) {
        return data == null ? null : MapstructUtils.convert(data, KnowledgeDocumentBO.class);
    }

    private List<KnowledgeDocumentBO> convertList(List<KnowledgeDocumentDO> data) {
        return MapstructUtils.convert(data, KnowledgeDocumentBO.class);
    }
}
