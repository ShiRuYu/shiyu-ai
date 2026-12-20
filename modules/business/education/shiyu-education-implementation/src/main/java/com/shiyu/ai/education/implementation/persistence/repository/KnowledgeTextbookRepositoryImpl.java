package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.KnowledgeTextbookBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.KnowledgeTextbookDO;
import com.shiyu.ai.education.implementation.persistence.mapper.KnowledgeTextbookMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 知识点教材出处的仓储实现，读写 edu_knowledge_textbook。
 * 查询均限定 tenant_id，可按章节、知识点或教材任一维度取关联列表；
 * 删除可按 id、按章节整批、按教材整批、或按知识点+章节精确删除。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class KnowledgeTextbookRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository
                .KnowledgeTextbookRepository {

    /**
     * edu_knowledge_textbook 表的数据访问 Mapper。
     */
    @Resource private KnowledgeTextbookMapper mapper;

    public void insert(TenantId tenantId, KnowledgeTextbookBO kt) {
        KnowledgeTextbookDO dataObj = MapstructUtils.convert(kt, KnowledgeTextbookDO.class);
        dataObj.setTenantId(tenantId.value());
        EducationWriteGuard.require(mapper.insert(dataObj), "insert knowledge textbook");
    }

    public void deleteById(TenantId tenantId, Long id) {
        EducationWriteGuard.require(
                mapper.deleteByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeTextbookDO::getTenantId, tenantId.value())
                                .eq(KnowledgeTextbookDO::getId, id)),
                "delete knowledge textbook");
    }

    public void deleteByChapterId(TenantId tenantId, Long cid) {
        mapper.deleteByQuery(
                QueryWrapper.create()
                        .eq(KnowledgeTextbookDO::getTenantId, tenantId.value())
                        .eq("chapter_id", cid));
    }

    public void deleteByKnowledgeIdAndChapterId(TenantId tenantId, Long kid, Long cid) {
        mapper.deleteByQuery(
                QueryWrapper.create()
                        .eq(KnowledgeTextbookDO::getTenantId, tenantId.value())
                        .eq("knowledge_id", kid)
                        .eq("chapter_id", cid));
    }

    public List<KnowledgeTextbookBO> selectByChapterId(TenantId tenantId, Long cid) {
        return MapstructUtils.convert(
                mapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeTextbookDO::getTenantId, tenantId.value())
                                .eq("chapter_id", cid)),
                KnowledgeTextbookBO.class);
    }

    public List<KnowledgeTextbookBO> selectByKnowledgeId(TenantId tenantId, Long kid) {
        return MapstructUtils.convert(
                mapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeTextbookDO::getTenantId, tenantId.value())
                                .eq("knowledge_id", kid)),
                KnowledgeTextbookBO.class);
    }

    public List<KnowledgeTextbookBO> selectByTextbookId(TenantId tenantId, Long tid) {
        return MapstructUtils.convert(
                mapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeTextbookDO::getTenantId, tenantId.value())
                                .eq("textbook_id", tid)),
                KnowledgeTextbookBO.class);
    }

    public void deleteByTextbookId(TenantId tenantId, Long tid) {
        mapper.deleteByQuery(
                QueryWrapper.create()
                        .eq(KnowledgeTextbookDO::getTenantId, tenantId.value())
                        .eq("textbook_id", tid));
    }
}
