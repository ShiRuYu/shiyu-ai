package com.shiyu.ai.agent.implementation.runtime.port;

import com.shiyu.ai.agent.implementation.runtime.model.PromptTemplate;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;
import java.util.Optional;

/**
 * 提示词模板仓储端口：模板按租户与所有者隔离持久化（AGENT_PROMPT_TEMPLATE 表），
 * 变更方法返回实际生效行数，调用方据此判定不存在/不属于本人。
 */
public interface PromptTemplateRepository {
    /**
     * 新增一个提示词模板；标识已存在时失败，不覆盖已有模板。
     *
     * @param template 待保存的模板快照，含租户、所有者、变量列表与状态
     */
    void insert(PromptTemplate template);

    /**
     * 列出某所有者的全部模板（不分草稿/已发布），按创建时间、标识升序。
     *
     * @param tenantId 模板所属租户
     * @param ownerUserId 模板所有者用户标识
     * @return 模板列表，无匹配时为空列表
     */
    List<PromptTemplate> list(TenantId tenantId, long ownerUserId);

    /**
     * 按标识查模板，并校验租户与所有者都匹配，防止跨所有者读取。
     *
     * @param id 模板标识
     * @param tenantId 模板所属租户
     * @param ownerUserId 模板所有者用户标识
     * @return 命中的模板；不存在或租户、所有者不符时为 empty
     */
    Optional<PromptTemplate> find(String id, TenantId tenantId, long ownerUserId);

    /**
     * 把模板状态改为 PUBLISHED 并刷新更新时间，仅当租户与所有者匹配时生效。
     *
     * @param template 发布后的模板快照，其 updatedAt 写入 UPDATED_AT
     * @return 生效行数；模板不存在或租户、所有者不符时为 0
     */
    int publish(PromptTemplate template);

    /**
     * 删除模板，仅当租户与所有者都匹配时生效。
     *
     * @param id 模板标识
     * @param tenantId 模板所属租户
     * @param ownerUserId 模板所有者用户标识
     * @return 生效行数；模板不存在或租户、所有者不符时为 0
     */
    int delete(String id, TenantId tenantId, long ownerUserId);
}
