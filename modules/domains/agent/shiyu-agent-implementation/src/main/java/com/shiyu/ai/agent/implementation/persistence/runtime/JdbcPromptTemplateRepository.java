package com.shiyu.ai.agent.implementation.persistence.runtime;

import com.shiyu.ai.agent.implementation.runtime.model.PromptTemplate;
import com.shiyu.ai.agent.implementation.runtime.port.PromptTemplateRepository;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/**
 * 提示词模板的 JDBC 仓储：读写 AGENT_PROMPT_TEMPLATE 表，均带租户与所有者条件
 * 并校验当前 TenantScope；变量名列表以 JSON 数组存 VARIABLES_JSON。
 */
@Repository
public class JdbcPromptTemplateRepository implements PromptTemplateRepository {
    /** 访问 AGENT_PROMPT_TEMPLATE 表的 JdbcTemplate。 */
    private final JdbcTemplate jdbc;

    /**
     * 注入访问提示词模板表的 JdbcTemplate。
     *
     * @param jdbc 访问 AGENT_PROMPT_TEMPLATE 表的 JdbcTemplate
     */
    public JdbcPromptTemplateRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 将新模板写入 AGENT_PROMPT_TEMPLATE 一行；租户须与当前 TenantScope 一致。
     *
     * @param template 待插入的模板快照，其 tenantId 决定 TENANT_ID、ownerUserId 决定 OWNER_USER_ID
     */
    @Override
    public void insert(PromptTemplate template) {
        jdbc.update(
                "INSERT INTO AGENT_PROMPT_TEMPLATE"
                        + " (ID,TENANT_ID,OWNER_USER_ID,NAME,TEMPLATE,VARIABLES_JSON,STATUS,"
                        + "CREATED_AT,UPDATED_AT) VALUES (?,?,?,?,?,?,?,?,?)",
                template.id(),
                tenant(new TenantId(template.tenantId())),
                template.ownerUserId(),
                template.name(),
                template.template(),
                JSONUtils.toJsonString(template.variables()),
                template.status(),
                Timestamp.from(template.createdAt()),
                Timestamp.from(template.updatedAt()));
    }

    /**
     * 列出该租户下所有者的全部模板，按创建时间、标识升序。
     *
     * @param tenantId 模板所属租户，须与当前 TenantScope 一致
     * @param ownerUserId 模板所有者用户标识
     * @return 模板列表，无匹配时为空列表
     */
    @Override
    public List<PromptTemplate> list(TenantId tenantId, long ownerUserId) {
        return jdbc.query(
                "SELECT * FROM AGENT_PROMPT_TEMPLATE WHERE TENANT_ID=? AND OWNER_USER_ID=?"
                        + " ORDER BY CREATED_AT ASC, ID ASC",
                this::map,
                tenant(tenantId),
                ownerUserId);
    }

    /**
     * 按标识、租户与所有者查单个模板。
     *
     * @param id 模板标识
     * @param tenantId 模板所属租户，须与当前 TenantScope 一致
     * @param ownerUserId 模板所有者用户标识
     * @return 命中的模板；不存在或不属于该所有者时为 empty
     */
    @Override
    public Optional<PromptTemplate> find(String id, TenantId tenantId, long ownerUserId) {
        return jdbc.query(
                        "SELECT * FROM AGENT_PROMPT_TEMPLATE WHERE ID=? AND TENANT_ID=?"
                                + " AND OWNER_USER_ID=?",
                        this::map,
                        id,
                        tenant(tenantId),
                        ownerUserId)
                .stream()
                .findFirst();
    }

    /**
     * 把模板状态改为 PUBLISHED 并刷新 UPDATED_AT，仅租户与所有者匹配时生效。
     *
     * @param template 发布后的模板快照
     * @return 生效行数；不存在或租户、所有者不符时为 0
     */
    @Override
    public int publish(PromptTemplate template) {
        return jdbc.update(
                "UPDATE AGENT_PROMPT_TEMPLATE SET STATUS='PUBLISHED', UPDATED_AT=?"
                        + " WHERE ID=? AND TENANT_ID=? AND OWNER_USER_ID=?",
                Timestamp.from(template.updatedAt()),
                template.id(),
                tenant(new TenantId(template.tenantId())),
                template.ownerUserId());
    }

    /**
     * 删除模板，仅租户与所有者匹配时生效。
     *
     * @param id 模板 id
     * @param tenantId 租户，须与当前 TenantScope 一致
     * @param ownerUserId 所有者用户 id
     * @return 生效行数；不存在或租户、所有者不符时为 0
     */
    @Override
    public int delete(String id, TenantId tenantId, long ownerUserId) {
        return jdbc.update(
                "DELETE FROM AGENT_PROMPT_TEMPLATE WHERE ID=? AND TENANT_ID=?"
                        + " AND OWNER_USER_ID=?",
                id,
                tenant(tenantId),
                ownerUserId);
    }

    private PromptTemplate map(ResultSet rs, int rowNum) throws SQLException {
        String variablesJson = rs.getString("VARIABLES_JSON");
        List<String> variables =
                variablesJson == null
                        ? List.of()
                        : JSONUtils.parseArray(variablesJson, String.class);
        return new PromptTemplate(
                rs.getString("ID"),
                rs.getLong("TENANT_ID"),
                rs.getLong("OWNER_USER_ID"),
                rs.getString("NAME"),
                rs.getString("TEMPLATE"),
                variables == null ? List.of() : List.copyOf(variables),
                rs.getString("STATUS"),
                rs.getTimestamp("CREATED_AT").toInstant(),
                rs.getTimestamp("UPDATED_AT").toInstant());
    }

    private static long tenant(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId is required");
        TenantScope.requireMatches(tenantId);
        return tenantId.value();
    }
}
