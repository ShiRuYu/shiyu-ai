package com.shiyu.ai.conversation.implementation.infrastructure.persistence.repository;

import com.shiyu.ai.conversation.implementation.domain.chat.model.LorebookEntry;

import com.shiyu.ai.conversation.implementation.domain.chat.model.PromptTemplateVersion;

import com.shiyu.ai.conversation.implementation.domain.chat.model.CharacterCardV2;

import com.shiyu.ai.conversation.implementation.domain.chat.model.Persona;

import com.shiyu.ai.conversation.implementation.domain.chat.model.GroupChatAsset;

import com.shiyu.ai.conversation.implementation.domain.chat.model.GroupChat;

import com.shiyu.ai.conversation.implementation.domain.chat.model.LorebookAsset;

import com.shiyu.ai.conversation.implementation.domain.chat.model.SpeakerPolicy;

import com.shiyu.ai.conversation.implementation.domain.chat.model.CharacterAsset;

import com.shiyu.ai.conversation.implementation.domain.chat.model.PersonaAsset;

import com.shiyu.ai.common.foundation.jdbc.JdbcDialect;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.conversation.implementation.domain.port.ChatProductRepository;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

/**
 * ChatProductRepository 的 JDBC 实现（agentDataSource）。
 * 角色卡 / Persona / 世界书条目 / 群聊参与者以 JSON 列整体存取，save 用方言适配的 upsert
 * 按 id 覆盖；提示词模板版本只追加插入。每次调用先校验租户与当前 TenantScope 一致。
 */
@Component
public class JdbcChatProductRepository implements ChatProductRepository {
    /**
     * 基于 agent 数据源的 JDBC 访问入口。
     */
    private final JdbcTemplate jdbc;
    /**
     * 探测得到的数据库方言，用于生成 upsert 语法。
     */
    private final JdbcDialect dialect;

    /**
     * 以 agent 数据源建 JdbcTemplate，并探测数据库方言以决定 upsert 语法。
     *
     * @param dataSource agent 数据源
     */
    public JdbcChatProductRepository(@Qualifier("agentDataSource") DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.dialect = JdbcDialect.detect(jdbc);
    }

    /**
     * upsert CHAT_CHARACTER_ASSET：卡片序列化为 CARD_JSON，连同可见性与 PNG 数据按 id 覆盖内容列；冲突时先校验既有行租户与属主一致，租户/属主/创建时间不被覆盖；
     * 资产租户须与当前上下文一致。
     *
     * @param asset 待保存的角色卡资产
     * @return 入参资产本身（不回读）
     */
    @Override
    public CharacterAsset saveCharacter(CharacterAsset asset) {
        tenant(new TenantId(asset.tenantId()));
        requireSameOwner("CHAT_CHARACTER_ASSET", asset.id(), asset.tenantId(), asset.ownerUserId());
        jdbc.update(
                dialect.upsert(
                        "CHAT_CHARACTER_ASSET",
                        List.of(
                                "ID",
                                "TENANT_ID",
                                "OWNER_USER_ID",
                                "CARD_JSON",
                                "VISIBILITY",
                                "PNG_DATA",
                                "CREATED_AT",
                                "UPDATED_AT"),
                        "?, ?, ?, ?, ?, ?, ?, ?",
                        List.of("ID"),
                        List.of(
                                "CARD_JSON",
                                "VISIBILITY",
                                "PNG_DATA",
                                "UPDATED_AT")),
                asset.id(),
                asset.tenantId(),
                asset.ownerUserId(),
                JSONUtils.toJsonString(asset.card()),
                asset.visibility(),
                asset.pngData(),
                ts(asset.createdAt()),
                ts(asset.updatedAt()));
        return asset;
    }

    /**
     * 按租户 + 属主 + id 查 CHAT_CHARACTER_ASSET，CARD_JSON 反序列化为角色卡。
     *
     * @param tenant 资产所属租户
     * @param owner 资产属主用户 id
     * @param id 角色卡资产 id
     * @return 命中的角色卡；不存在或非属主时为空
     */
    @Override
    public Optional<CharacterAsset> findCharacter(TenantId tenant, long owner, String id) {
        long value = tenant(tenant);
        return jdbc
                .query(
                        "SELECT * FROM CHAT_CHARACTER_ASSET WHERE TENANT_ID=? AND OWNER_USER_ID=?"
                                + " AND ID=?",
                        (r, n) -> character(r, value, owner),
                        value,
                        owner,
                        id)
                .stream()
                .findFirst();
    }

    /**
     * 按租户 + id 查卡，放行属主本人或可见性为 PUBLIC / TENANT 的卡；
     * 返回资产的属主取行内真实属主，他人 PRIVATE 卡不可见。
     *
     * @param tenant 资产所属租户
     * @param requester 发起访问的用户 id
     * @param id 角色卡资产 id
     * @return 可访问的角色卡；不存在或无权访问时为空
     */
    @Override
    public Optional<CharacterAsset> findCharacterForAccess(
            TenantId tenant, long requester, String id) {
        long value = tenant(tenant);
        return jdbc
                .query(
                        "SELECT * FROM CHAT_CHARACTER_ASSET WHERE TENANT_ID=? AND ID=? AND"
                                + " (OWNER_USER_ID=? OR VISIBILITY IN ('PUBLIC','TENANT'))",
                        (r, n) -> character(r, value, r.getLong("OWNER_USER_ID")),
                        value,
                        id,
                        requester)
                .stream()
                .findFirst();
    }

    /**
     * 查属主自己的全部角色卡（不含他人公开卡），按 UPDATED_AT 倒序、ID 升序。
     *
     * @param tenant 资产所属租户
     * @param owner 资产属主用户 id
     * @return 角色卡列表，无数据时为空列表
     */
    @Override
    public List<CharacterAsset> listCharacters(TenantId tenant, long owner) {
        long value = tenant(tenant);
        return jdbc.query(
                "SELECT * FROM CHAT_CHARACTER_ASSET WHERE TENANT_ID=? AND OWNER_USER_ID=? ORDER BY"
                        + " UPDATED_AT DESC,ID ASC",
                (r, n) -> character(r, value, owner),
                value,
                owner);
    }

    /**
     * 按租户 + 属主 + id 物理删除角色卡行；未命中时静默无操作。
     *
     * @param tenant 资产所属租户
     * @param owner 资产属主用户 id
     * @param id 角色卡资产 id
     */
    @Override
    public void deleteCharacter(TenantId tenant, long owner, String id) {
        jdbc.update(
                "DELETE FROM CHAT_CHARACTER_ASSET WHERE TENANT_ID=? AND OWNER_USER_ID=? AND ID=?",
                tenant(tenant),
                owner,
                id);
    }

    /**
     * upsert CHAT_PERSONA_ASSET：Persona 序列化为 PERSONA_JSON，按 id 覆盖内容列；冲突时先校验既有行租户与属主一致，租户/属主/创建时间不被覆盖；
     * 资产租户须与当前上下文一致。
     *
     * @param asset 待保存的 Persona 资产
     * @return 入参资产本身（不回读）
     */
    @Override
    public PersonaAsset savePersona(PersonaAsset asset) {
        tenant(new TenantId(asset.tenantId()));
        requireSameOwner("CHAT_PERSONA_ASSET", asset.id(), asset.tenantId(), asset.ownerUserId());
        jdbc.update(
                dialect.upsert(
                        "CHAT_PERSONA_ASSET",
                        List.of(
                                "ID",
                                "TENANT_ID",
                                "OWNER_USER_ID",
                                "PERSONA_JSON",
                                "CREATED_AT",
                                "UPDATED_AT"),
                        "?, ?, ?, ?, ?, ?",
                        List.of("ID"),
                        List.of(
                                "PERSONA_JSON",
                                "UPDATED_AT")),
                asset.id(),
                asset.tenantId(),
                asset.ownerUserId(),
                JSONUtils.toJsonString(asset.persona()),
                ts(asset.createdAt()),
                ts(asset.updatedAt()));
        return asset;
    }

    /**
     * 按租户 + 属主 + id 查 CHAT_PERSONA_ASSET，PERSONA_JSON 反序列化为 Persona。
     *
     * @param tenant 资产所属租户
     * @param owner 资产属主用户 id
     * @param id Persona 资产 id
     * @return 命中的 Persona；不存在或非属主时为空
     */
    @Override
    public Optional<PersonaAsset> findPersona(TenantId tenant, long owner, String id) {
        long value = tenant(tenant);
        return jdbc
                .query(
                        "SELECT * FROM CHAT_PERSONA_ASSET WHERE TENANT_ID=? AND OWNER_USER_ID=? AND"
                                + " ID=?",
                        (r, n) ->
                                new PersonaAsset(
                                        r.getString("ID"),
                                        value,
                                        owner,
                                        JSONUtils.parseObject(
                                                r.getString("PERSONA_JSON"), Persona.class),
                                        instant(r.getTimestamp("CREATED_AT")),
                                        instant(r.getTimestamp("UPDATED_AT"))),
                        value,
                        owner,
                        id)
                .stream()
                .findFirst();
    }

    /**
     * 查属主的全部 Persona，按 UPDATED_AT 倒序、ID 升序。
     *
     * @param tenant 资产所属租户
     * @param owner 资产属主用户 id
     * @return Persona 列表，无数据时为空列表
     */
    @Override
    public List<PersonaAsset> listPersonas(TenantId tenant, long owner) {
        long value = tenant(tenant);
        return jdbc.query(
                "SELECT * FROM CHAT_PERSONA_ASSET WHERE TENANT_ID=? AND OWNER_USER_ID=? ORDER BY"
                        + " UPDATED_AT DESC,ID ASC",
                (r, n) ->
                        new PersonaAsset(
                                r.getString("ID"),
                                value,
                                owner,
                                JSONUtils.parseObject(r.getString("PERSONA_JSON"), Persona.class),
                                instant(r.getTimestamp("CREATED_AT")),
                                instant(r.getTimestamp("UPDATED_AT"))),
                value,
                owner);
    }

    /**
     * 按租户 + 属主 + id 物理删除 Persona 行；未命中时静默无操作。
     *
     * @param tenant 资产所属租户
     * @param owner 资产属主用户 id
     * @param id Persona 资产 id
     */
    @Override
    public void deletePersona(TenantId tenant, long owner, String id) {
        jdbc.update(
                "DELETE FROM CHAT_PERSONA_ASSET WHERE TENANT_ID=? AND OWNER_USER_ID=? AND ID=?",
                tenant(tenant),
                owner,
                id);
    }

    /**
     * upsert CHAT_LOREBOOK_ASSET：条目序列化为 ENTRY_JSON，按 id 覆盖内容列；冲突时先校验既有行租户与属主一致，租户/属主/创建时间不被覆盖；
     * 资产租户须与当前上下文一致。
     *
     * @param asset 待保存的世界书条目资产
     * @return 入参资产本身（不回读）
     */
    @Override
    public LorebookAsset saveLorebook(LorebookAsset asset) {
        tenant(new TenantId(asset.tenantId()));
        requireSameOwner("CHAT_LOREBOOK_ASSET", asset.id(), asset.tenantId(), asset.ownerUserId());
        jdbc.update(
                dialect.upsert(
                        "CHAT_LOREBOOK_ASSET",
                        List.of(
                                "ID",
                                "TENANT_ID",
                                "OWNER_USER_ID",
                                "ENTRY_JSON",
                                "CREATED_AT",
                                "UPDATED_AT"),
                        "?, ?, ?, ?, ?, ?",
                        List.of("ID"),
                        List.of(
                                "ENTRY_JSON",
                                "UPDATED_AT")),
                asset.id(),
                asset.tenantId(),
                asset.ownerUserId(),
                JSONUtils.toJsonString(asset.entry()),
                ts(asset.createdAt()),
                ts(asset.updatedAt()));
        return asset;
    }

    /**
     * 按租户 + 属主 + id 查 CHAT_LOREBOOK_ASSET，ENTRY_JSON 反序列化为世界书条目。
     *
     * @param tenant 资产所属租户
     * @param owner 资产属主用户 id
     * @param id 世界书条目资产 id
     * @return 命中的世界书条目；不存在或非属主时为空
     */
    @Override
    public Optional<LorebookAsset> findLorebook(TenantId tenant, long owner, String id) {
        long value = tenant(tenant);
        return jdbc
                .query(
                        "SELECT * FROM CHAT_LOREBOOK_ASSET WHERE TENANT_ID=? AND OWNER_USER_ID=?"
                                + " AND ID=?",
                        (r, n) ->
                                new LorebookAsset(
                                        r.getString("ID"),
                                        value,
                                        owner,
                                        JSONUtils.parseObject(
                                                r.getString("ENTRY_JSON"), LorebookEntry.class),
                                        instant(r.getTimestamp("CREATED_AT")),
                                        instant(r.getTimestamp("UPDATED_AT"))),
                        value,
                        owner,
                        id)
                .stream()
                .findFirst();
    }

    /**
     * 查属主的全部世界书条目，按 UPDATED_AT 倒序、ID 升序。
     *
     * @param tenant 资产所属租户
     * @param owner 资产属主用户 id
     * @return 世界书条目列表，无数据时为空列表
     */
    @Override
    public List<LorebookAsset> listLorebooks(TenantId tenant, long owner) {
        long value = tenant(tenant);
        return jdbc.query(
                "SELECT * FROM CHAT_LOREBOOK_ASSET WHERE TENANT_ID=? AND OWNER_USER_ID=? ORDER BY"
                        + " UPDATED_AT DESC,ID ASC",
                (r, n) ->
                        new LorebookAsset(
                                r.getString("ID"),
                                value,
                                owner,
                                JSONUtils.parseObject(
                                        r.getString("ENTRY_JSON"), LorebookEntry.class),
                                instant(r.getTimestamp("CREATED_AT")),
                                instant(r.getTimestamp("UPDATED_AT"))),
                value,
                owner);
    }

    /**
     * 按租户 + 属主 + id 物理删除世界书条目行；未命中时静默无操作。
     *
     * @param tenant 资产所属租户
     * @param owner 资产属主用户 id
     * @param id 世界书条目资产 id
     */
    @Override
    public void deleteLorebook(TenantId tenant, long owner, String id) {
        jdbc.update(
                "DELETE FROM CHAT_LOREBOOK_ASSET WHERE TENANT_ID=? AND OWNER_USER_ID=? AND ID=?",
                tenant(tenant),
                owner,
                id);
    }

    /**
     * 向 CHAT_PROMPT_TEMPLATE 插入一条新版本（不做 upsert，id 重复抛 DuplicateKeyException）；
     * 变量模式与测试用例序列化为 JSON，publishedAt 可为空；租户与属主取自参数。
     *
     * @param version 待追加的模板版本
     * @param tenant 版本所属租户
     * @param owner 版本属主用户 id
     * @return 入参版本本身（不回读）
     */
    @Override
    public PromptTemplateVersion savePrompt(
            PromptTemplateVersion version, TenantId tenant, long owner) {
        long value = tenant(tenant);
        jdbc.update(
                "INSERT INTO CHAT_PROMPT_TEMPLATE"
                    + " (ID,TENANT_ID,OWNER_USER_ID,TEMPLATE_ID,VERSION,STATUS,BODY,VARIABLE_SCHEMA,TEST_CASES,CREATED_AT,PUBLISHED_AT)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                version.id(),
                value,
                owner,
                version.templateId(),
                version.version(),
                version.status(),
                version.body(),
                JSONUtils.toJsonString(version.variableSchema()),
                JSONUtils.toJsonString(version.testCases()),
                ts(version.createdAt()),
                version.publishedAt() == null ? null : ts(version.publishedAt()));
        return version;
    }

    /**
     * 查属主的模板版本，按 TEMPLATE_ID 升序、VERSION 倒序、ID 升序。
     *
     * @param tenant 版本所属租户
     * @param owner 版本属主用户 id
     * @param templateId 只看该模板；为 null 时不按模板过滤
     * @return 版本列表，无数据时为空列表
     */
    @Override
    public List<PromptTemplateVersion> listPrompts(TenantId tenant, long owner, String templateId) {
        long value = tenant(tenant);
        return jdbc.query(
                "SELECT * FROM CHAT_PROMPT_TEMPLATE WHERE TENANT_ID=? AND OWNER_USER_ID=? AND (? IS"
                        + " NULL OR TEMPLATE_ID=?) ORDER BY TEMPLATE_ID, VERSION DESC, ID ASC",
                (r, n) ->
                        new PromptTemplateVersion(
                                r.getString("ID"),
                                r.getString("TEMPLATE_ID"),
                                r.getInt("VERSION"),
                                r.getString("STATUS"),
                                r.getString("BODY"),
                                JSONUtils.parseObject(
                                        r.getString("VARIABLE_SCHEMA"),
                                        new tools.jackson.core.type.TypeReference<
                                                java.util.Map<String, String>>() {}),
                                JSONUtils.parseObject(
                                        r.getString("TEST_CASES"),
                                        new tools.jackson.core.type.TypeReference<
                                                java.util.List<String>>() {}),
                                instant(r.getTimestamp("CREATED_AT")),
                                instant(r.getTimestamp("PUBLISHED_AT"))),
                value,
                owner,
                templateId,
                templateId);
    }

    /**
     * upsert CHAT_GROUP_CHAT：参与者序列化为 PARTICIPANTS_JSON，发言策略存枚举名，
     * 最大轮次与 token 预算存独立列，按 id 覆盖内容列；冲突时先校验既有行租户与属主一致，
     * 租户/属主/创建时间不被覆盖；资产租户须与当前上下文一致。
     *
     * @param asset 待保存的群聊资产
     * @return 入参资产本身（不回读）
     */
    @Override
    public GroupChatAsset saveGroup(GroupChatAsset asset) {
        tenant(new TenantId(asset.tenantId()));
        requireSameOwner("CHAT_GROUP_CHAT", asset.id(), asset.tenantId(), asset.ownerUserId());
        jdbc.update(
                dialect.upsert(
                        "CHAT_GROUP_CHAT",
                        List.of(
                                "ID",
                                "TENANT_ID",
                                "OWNER_USER_ID",
                                "NAME",
                                "PARTICIPANTS_JSON",
                                "SPEAKER_POLICY",
                                "MAX_TURNS",
                                "TOKEN_BUDGET",
                                "CREATED_AT",
                                "UPDATED_AT"),
                        "?, ?, ?, ?, ?, ?, ?, ?, ?, ?",
                        List.of("ID"),
                        List.of(
                                "NAME",
                                "PARTICIPANTS_JSON",
                                "SPEAKER_POLICY",
                                "MAX_TURNS",
                                "TOKEN_BUDGET",
                                "UPDATED_AT")),
                asset.id(),
                asset.tenantId(),
                asset.ownerUserId(),
                asset.group().name(),
                JSONUtils.toJsonString(asset.group().participants()),
                asset.group().speakerPolicy().name(),
                asset.group().maxTurns(),
                asset.group().tokenBudget(),
                ts(asset.createdAt()),
                ts(asset.updatedAt()));
        return asset;
    }

    /**
     * 按租户 + 属主 + id 查 CHAT_GROUP_CHAT，参与者 JSON 与发言策略枚举名还原为群聊配置。
     *
     * @param tenant 资产所属租户
     * @param owner 资产属主用户 id
     * @param id 群聊资产 id
     * @return 命中的群聊配置；不存在或非属主时为空
     */
    @Override
    public Optional<GroupChatAsset> findGroup(TenantId tenant, long owner, String id) {
        long value = tenant(tenant);
        return jdbc
                .query(
                        "SELECT * FROM CHAT_GROUP_CHAT WHERE TENANT_ID=? AND OWNER_USER_ID=? AND"
                                + " ID=?",
                        (r, n) -> group(r, value, owner),
                        value,
                        owner,
                        id)
                .stream()
                .findFirst();
    }

    /**
     * 查属主的全部群聊配置，按 UPDATED_AT 倒序、ID 升序。
     *
     * @param tenant 资产所属租户
     * @param owner 资产属主用户 id
     * @return 群聊配置列表，无数据时为空列表
     */
    @Override
    public List<GroupChatAsset> listGroups(TenantId tenant, long owner) {
        long value = tenant(tenant);
        return jdbc.query(
                "SELECT * FROM CHAT_GROUP_CHAT WHERE TENANT_ID=? AND OWNER_USER_ID=? ORDER BY"
                        + " UPDATED_AT DESC,ID ASC",
                (r, n) -> group(r, value, owner),
                value,
                owner);
    }

    /**
     * 按租户 + 属主 + id 物理删除群聊配置行；未命中时静默无操作。
     *
     * @param tenant 资产所属租户
     * @param owner 资产属主用户 id
     * @param id 群聊资产 id
     */
    @Override
    public void deleteGroup(TenantId tenant, long owner, String id) {
        jdbc.update(
                "DELETE FROM CHAT_GROUP_CHAT WHERE TENANT_ID=? AND OWNER_USER_ID=? AND ID=?",
                tenant(tenant),
                owner,
                id);
    }

    @SuppressWarnings("unchecked")
    private GroupChatAsset group(java.sql.ResultSet r, long tenant, long owner)
            throws java.sql.SQLException {
        List<GroupChat.Participant> participants =
                ((List<?>) JSONUtils.parseObject(r.getString("PARTICIPANTS_JSON"), List.class))
                        .stream()
                                .map(
                                        value ->
                                                JSONUtils.parseObject(
                                                        JSONUtils.toJsonString(value),
                                                        GroupChat.Participant.class))
                                .toList();
        GroupChat chat =
                new GroupChat(
                        r.getString("ID"),
                        r.getString("NAME"),
                        participants,
                        SpeakerPolicy.valueOf(r.getString("SPEAKER_POLICY")),
                        r.getInt("MAX_TURNS"),
                        r.getInt("TOKEN_BUDGET"));
        return new GroupChatAsset(
                chat.id(),
                tenant,
                owner,
                chat,
                instant(r.getTimestamp("CREATED_AT")),
                instant(r.getTimestamp("UPDATED_AT")));
    }

    /**
     * upsert 前校验同 id 既有行（若有）的租户与属主与待保存资产一致，
     * 防止以他人资产 id 冲突写入劫持或覆盖其内容；不一致时抛错且不写入。
     * 与更新列不含租户/属主/创建时间共同保证属主不可被冲突覆盖。
     *
     * @param table 资产表名（内部常量，非外部输入）
     * @param id 资产 id
     * @param tenantId 待保存资产的租户
     * @param ownerUserId 待保存资产的属主
     */
    private void requireSameOwner(String table, String id, long tenantId, long ownerUserId) {
        List<long[]> existing =
                jdbc.query(
                        "SELECT TENANT_ID,OWNER_USER_ID FROM " + table + " WHERE ID=?",
                        (r, n) -> new long[] {r.getLong("TENANT_ID"), r.getLong("OWNER_USER_ID")},
                        id);
        if (!existing.isEmpty()
                && (existing.get(0)[0] != tenantId || existing.get(0)[1] != ownerUserId)) {
            throw new IllegalStateException("asset belongs to another owner");
        }
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.from(i == null ? Instant.now() : i);
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static long tenant(TenantId tenant) {
        TenantId value = java.util.Objects.requireNonNull(tenant, "tenantId must not be null");
        TenantScope.requireMatches(value);
        return value.value();
    }

    private static CharacterAsset character(java.sql.ResultSet r, long tenant, long owner)
            throws java.sql.SQLException {
        return new CharacterAsset(
                r.getString("ID"),
                tenant,
                owner,
                JSONUtils.parseObject(r.getString("CARD_JSON"), CharacterCardV2.class),
                r.getString("VISIBILITY"),
                r.getBytes("PNG_DATA"),
                instant(r.getTimestamp("CREATED_AT")),
                instant(r.getTimestamp("UPDATED_AT")));
    }
}
