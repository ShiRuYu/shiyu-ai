package com.shiyu.ai.conversation.implementation.domain.port;

import com.shiyu.ai.conversation.implementation.domain.chat.model.CharacterAsset;
import com.shiyu.ai.conversation.implementation.domain.chat.model.GroupChatAsset;
import com.shiyu.ai.conversation.implementation.domain.chat.model.LorebookAsset;
import com.shiyu.ai.conversation.implementation.domain.chat.model.PersonaAsset;
import com.shiyu.ai.conversation.implementation.domain.chat.model.PromptTemplateVersion;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;
import java.util.Optional;

/**
 * 聊天产品资产仓储端口：角色卡、Persona、世界书条目、提示词模板版本与群聊配置的持久化。
 * 读写一律按租户 + 属主隔离（角色卡另有可见性放行，见 {@link #findCharacterForAccess}）；
 * save 为按 id 的 upsert 覆盖写入（冲突时校验既有行租户与属主一致，属主列不被覆盖），delete 为物理删除且对不存在或非属主记录静默无操作；
 * 提示词模板只追加新版本，不提供更新与删除。
 */
public interface ChatProductRepository {
    /**
     * 按 id upsert 角色卡资产（卡片 JSON、可见性与 PNG 数据一并覆盖；同 id 属他人时抛错，租户与属主列不被覆盖）。
     *
     * @param asset 待保存的角色卡资产，其租户须与当前租户上下文一致
     * @return 入参资产本身（不回读数据库）
     */
    CharacterAsset saveCharacter(CharacterAsset asset);

    /**
     * 按租户 + 属主 + id 精确查询角色卡，不做可见性放行。
     *
     * @param tenantId 资产所属租户
     * @param ownerUserId 资产属主用户 id
     * @param id 角色卡资产 id
     * @return 命中的角色卡；不存在或不属于该属主时为空
     */
    Optional<CharacterAsset> findCharacter(TenantId tenantId, long ownerUserId, String id);

    /**
     * 按访问权限查询角色卡：属主本人，或同租户内可见性为 PUBLIC / TENANT 的卡。
     * 默认实现仅查属主本人，JDBC 实现覆盖为带可见性放行的查询；返回资产的属主为真实属主。
     *
     * @param tenantId 资产所属租户
     * @param requesterUserId 发起访问的用户 id
     * @param id 角色卡资产 id
     * @return 可访问的角色卡；不存在或无权访问时为空
     */
    default Optional<CharacterAsset> findCharacterForAccess(
            TenantId tenantId, long requesterUserId, String id) {
        return findCharacter(tenantId, requesterUserId, id);
    }

    /**
     * 列出属主自己的全部角色卡（不含他人公开卡），按更新时间倒序、id 升序。
     *
     * @param tenantId 资产所属租户
     * @param ownerUserId 资产属主用户 id
     * @return 角色卡列表，无数据时为空列表
     */
    List<CharacterAsset> listCharacters(TenantId tenantId, long ownerUserId);

    /**
     * 物理删除属主自己的角色卡；不存在或非属主时静默无操作。
     *
     * @param tenantId 资产所属租户
     * @param ownerUserId 资产属主用户 id
     * @param id 角色卡资产 id
     */
    void deleteCharacter(TenantId tenantId, long ownerUserId, String id);

    /**
     * 按 id upsert Persona 资产（Persona 内容以 JSON 整体覆盖；同 id 属他人时抛错，租户与属主列不被覆盖）。
     *
     * @param asset 待保存的 Persona 资产，其租户须与当前租户上下文一致
     * @return 入参资产本身（不回读数据库）
     */
    PersonaAsset savePersona(PersonaAsset asset);

    /**
     * 按租户 + 属主 + id 精确查询 Persona。
     *
     * @param tenantId 资产所属租户
     * @param ownerUserId 资产属主用户 id
     * @param id Persona 资产 id
     * @return 命中的 Persona；不存在或不属于该属主时为空
     */
    Optional<PersonaAsset> findPersona(TenantId tenantId, long ownerUserId, String id);

    /**
     * 列出属主的全部 Persona，按更新时间倒序、id 升序。
     *
     * @param tenantId 资产所属租户
     * @param ownerUserId 资产属主用户 id
     * @return Persona 列表，无数据时为空列表
     */
    List<PersonaAsset> listPersonas(TenantId tenantId, long ownerUserId);

    /**
     * 物理删除属主自己的 Persona；不存在或非属主时静默无操作。
     *
     * @param tenantId 资产所属租户
     * @param ownerUserId 资产属主用户 id
     * @param id Persona 资产 id
     */
    void deletePersona(TenantId tenantId, long ownerUserId, String id);

    /**
     * 按 id upsert 世界书条目资产（条目内容以 JSON 整体覆盖；同 id 属他人时抛错，租户与属主列不被覆盖）。
     *
     * @param asset 待保存的世界书条目资产，其租户须与当前租户上下文一致
     * @return 入参资产本身（不回读数据库）
     */
    LorebookAsset saveLorebook(LorebookAsset asset);

    /**
     * 按租户 + 属主 + id 精确查询世界书条目。
     *
     * @param tenantId 资产所属租户
     * @param ownerUserId 资产属主用户 id
     * @param id 世界书条目资产 id
     * @return 命中的世界书条目；不存在或不属于该属主时为空
     */
    Optional<LorebookAsset> findLorebook(TenantId tenantId, long ownerUserId, String id);

    /**
     * 列出属主的全部世界书条目，按更新时间倒序、id 升序。
     *
     * @param tenantId 资产所属租户
     * @param ownerUserId 资产属主用户 id
     * @return 世界书条目列表，无数据时为空列表
     */
    List<LorebookAsset> listLorebooks(TenantId tenantId, long ownerUserId);

    /**
     * 物理删除属主自己的世界书条目；不存在或非属主时静默无操作。
     *
     * @param tenantId 资产所属租户
     * @param ownerUserId 资产属主用户 id
     * @param id 世界书条目资产 id
     */
    void deleteLorebook(TenantId tenantId, long ownerUserId, String id);

    /**
     * 追加一条提示词模板版本（纯插入、版本不可变，id 重复时抛数据访问异常）。
     * 租户与属主取自参数而非版本对象本身。
     *
     * @param version 待追加的模板版本（正文、变量模式、测试用例、状态与发布时间）
     * @param tenantId 版本所属租户
     * @param ownerUserId 版本属主用户 id
     * @return 入参版本本身（不回读数据库）
     */
    PromptTemplateVersion savePrompt(
            PromptTemplateVersion version, TenantId tenantId, long ownerUserId);

    /**
     * 列出属主的提示词模板版本，按模板 id 升序、版本号倒序、id 升序。
     *
     * @param tenantId 版本所属租户
     * @param ownerUserId 版本属主用户 id
     * @param templateId 只看该模板的版本；为 null 时返回属主全部模板的版本
     * @return 版本列表，无数据时为空列表
     */
    List<PromptTemplateVersion> listPrompts(TenantId tenantId, long ownerUserId, String templateId);

    /**
     * 按 id upsert 群聊配置资产（参与者 JSON、发言策略、最大轮次与 token 预算一并覆盖；同 id 属他人时抛错，租户与属主列不被覆盖）。
     *
     * @param asset 待保存的群聊资产，其租户须与当前租户上下文一致
     * @return 入参资产本身（不回读数据库）
     */
    GroupChatAsset saveGroup(GroupChatAsset asset);

    /**
     * 按租户 + 属主 + id 精确查询群聊配置。
     *
     * @param tenantId 资产所属租户
     * @param ownerUserId 资产属主用户 id
     * @param id 群聊资产 id
     * @return 命中的群聊配置；不存在或不属于该属主时为空
     */
    Optional<GroupChatAsset> findGroup(TenantId tenantId, long ownerUserId, String id);

    /**
     * 列出属主的全部群聊配置，按更新时间倒序、id 升序。
     *
     * @param tenantId 资产所属租户
     * @param ownerUserId 资产属主用户 id
     * @return 群聊配置列表，无数据时为空列表
     */
    List<GroupChatAsset> listGroups(TenantId tenantId, long ownerUserId);

    /**
     * 物理删除属主自己的群聊配置；不存在或非属主时静默无操作。
     *
     * @param tenantId 资产所属租户
     * @param ownerUserId 资产属主用户 id
     * @param id 群聊资产 id
     */
    void deleteGroup(TenantId tenantId, long ownerUserId, String id);
}
