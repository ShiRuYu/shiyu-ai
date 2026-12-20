package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.education.implementation.domain.model.KnowledgeTextbookBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 知识点与教材章节关联的存取端口：可按章节、知识点、教材三个方向查询，
 * 删除可按关联主键、整章清理或知识点加章节组合。
 */
public interface KnowledgeTextbookRepository {
    /**
     * 新增一条知识点与教材章节的关联，租户以 tenantId 为准写入；影响 0 行时抛 IllegalStateException。不回填生成的主键。
     *
     * @param tenantId 知识点教材关联所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param kt 待新增的关联，须填 knowledgeId、textbookId 与 chapterId。
     */
    void insert(TenantId tenantId, KnowledgeTextbookBO kt);

    /**
     * 按关联主键删除一条关联。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 知识点教材关联所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 关联主键。
     */
    void deleteById(TenantId tenantId, Long id);

    /**
     * 删除某教材章节下的全部知识点关联，供章节删除时清理；该章节本无关联时静默无操作。
     *
     * @param tenantId 知识点教材关联所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param cid 教材章节主键。
     */
    void deleteByChapterId(TenantId tenantId, Long cid);

    /**
     * 删除某知识点在某章节中的关联；无此关联时静默无操作。
     *
     * @param tenantId 知识点教材关联所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param kid 知识点。
     * @param cid 教材章节主键。
     */
    void deleteByKnowledgeIdAndChapterId(TenantId tenantId, Long kid, Long cid);

    /**
     * 取某教材章节挂载的全部知识点关联。
     *
     * @param tenantId 知识点教材关联所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param cid 教材章节主键。
     * @return 关联列表；章节未挂载知识点时返回空列表。
     */
    List<KnowledgeTextbookBO> selectByChapterId(TenantId tenantId, Long cid);

    /**
     * 取某知识点在各教材、章节中的全部定位关联。
     *
     * @param tenantId 知识点教材关联所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param kid 知识点。
     * @return 关联列表；知识点未定位到任何教材时返回空列表。
     */
    List<KnowledgeTextbookBO> selectByKnowledgeId(TenantId tenantId, Long kid);

    /**
     * 取某教材的全部知识点关联（含各章节）。
     *
     * @param tenantId 知识点教材关联所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param tid 教材。
     * @return 关联列表；教材未挂载知识点时返回空列表。
     */
    List<KnowledgeTextbookBO> selectByTextbookId(TenantId tenantId, Long tid);

    /**
     * 删除某教材下的全部知识点关联，供教材删除时清理；该教材本无关联时静默无操作。
     *
     * @param tenantId 知识点教材关联所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param tid 教材主键。
     */
    void deleteByTextbookId(TenantId tenantId, Long tid);
}
