package com.shiyu.ai.agent.implementation.evaluation.persistence;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalCase;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalDataset;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalMetric;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalResult;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalRun;
import com.shiyu.ai.agent.implementation.evaluation.port.EvaluationRepository;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import tools.jackson.core.type.TypeReference;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.sql.DataSource;

/**
 * 评测存储的 JDBC 实现，读写 {@code AGENT_EVAL_DATASET}、{@code AGENT_EVAL_CASE}、{@code AGENT_EVAL_RUN} 三张表。
 * 写入前校验记录租户与当前租户作用域一致，查询同样校验传入租户；用例元数据与逐条结果以 JSON 列保存，
 * 指标以枚举名保存。
 */
@Repository
public class JdbcEvaluationRepository implements EvaluationRepository {
    /** 基于 {@code agentDataSource} 的 JDBC 模板。 */
    private final JdbcTemplate jdbc;

    /**
     * 创建仓储。
     *
     * @param dataSource 名为 {@code agentDataSource} 的数据源
     */
    public JdbcEvaluationRepository(@Qualifier("agentDataSource") DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    /**
     * 把数据集插入 {@code AGENT_EVAL_DATASET}；记录租户与当前租户作用域不一致时拒绝写入。
     *
     * @param d 待保存的数据集
     */
    @Override
    public void insertDataset(EvalDataset d) {
        requireTenant(d.tenantId());
        jdbc.update(
                "INSERT INTO AGENT_EVAL_DATASET"
                        + " (ID,TENANT_ID,OWNER_USER_ID,NAME,DESCRIPTION,CREATED_AT) VALUES"
                        + " (?,?,?,?,?,?)",
                d.id(),
                d.tenantId(),
                d.ownerUserId(),
                d.name(),
                d.description(),
                ts(d.createdAt()));
    }

    /**
     * 按标识、租户与属主用户从 {@code AGENT_EVAL_DATASET} 查询数据集。
     *
     * @param id 数据集标识
     * @param tenantId 数据集所属租户，须与当前租户作用域一致
     * @param ownerUserId 属主用户标识
     * @return 匹配的数据集；不存在或归属不符时返回空
     */
    @Override
    public Optional<EvalDataset> findDataset(String id, TenantId tenantId, long ownerUserId) {
        TenantScope.requireMatches(tenantId);
        return jdbc
                .query(
                        "SELECT * FROM AGENT_EVAL_DATASET WHERE ID=? AND TENANT_ID=? AND"
                                + " OWNER_USER_ID=?",
                        (rs, n) ->
                                new EvalDataset(
                                        rs.getString("ID"),
                                        rs.getLong("TENANT_ID"),
                                        rs.getLong("OWNER_USER_ID"),
                                        rs.getString("NAME"),
                                        rs.getString("DESCRIPTION"),
                                        rs.getTimestamp("CREATED_AT").toInstant()),
                        id,
                        tenantId.value(),
                        ownerUserId)
                .stream()
                .findFirst();
    }

    /**
     * 把用例插入 {@code AGENT_EVAL_CASE}，元数据序列化为 JSON 列；租户作用域不一致时拒绝写入。
     *
     * @param c 待保存的用例
     */
    @Override
    public void insertCase(EvalCase c) {
        requireTenant(c.tenantId());
        jdbc.update(
                "INSERT INTO AGENT_EVAL_CASE"
                    + " (ID,DATASET_ID,TENANT_ID,INPUT_TEXT,EXPECTED_TEXT,METADATA_JSON,CREATED_AT)"
                    + " VALUES (?,?,?,?,?,?,?)",
                c.id(),
                c.datasetId(),
                c.tenantId(),
                c.input(),
                c.expected(),
                JSONUtils.toJsonString(c.metadata()),
                ts(c.createdAt()));
    }

    /**
     * 从 {@code AGENT_EVAL_CASE} 按数据集与租户查询全部用例，按创建时间、标识排序，元数据 JSON 反序列化为 Map。
     *
     * @param datasetId 数据集标识
     * @param tenantId 用例所属租户，须与当前租户作用域一致
     * @return 该数据集的用例列表
     */
    @Override
    public List<EvalCase> listCases(String datasetId, TenantId tenantId) {
        TenantScope.requireMatches(tenantId);
        return jdbc.query(
                "SELECT * FROM AGENT_EVAL_CASE WHERE DATASET_ID=? AND TENANT_ID=? ORDER BY"
                        + " CREATED_AT,ID",
                (rs, n) ->
                        new EvalCase(
                                rs.getString("ID"),
                                rs.getString("DATASET_ID"),
                                rs.getLong("TENANT_ID"),
                                rs.getString("INPUT_TEXT"),
                                rs.getString("EXPECTED_TEXT"),
                                parseMap(rs.getString("METADATA_JSON")),
                                rs.getTimestamp("CREATED_AT").toInstant()),
                datasetId,
                tenantId.value());
    }

    /**
     * 把运行记录插入 {@code AGENT_EVAL_RUN}：指标存枚举名，逐条结果序列化为 JSON 列，
     * 通过率原样保存；租户作用域不一致时拒绝写入。
     *
     * @param r 待保存的运行记录
     */
    @Override
    public void insertRun(EvalRun r) {
        requireTenant(r.tenantId());
        jdbc.update(
                "INSERT INTO AGENT_EVAL_RUN"
                    + " (ID,DATASET_ID,TENANT_ID,OWNER_USER_ID,APP_VERSION_ID,METRIC,STATUS,PASS_RATE,RESULTS_JSON,CREATED_AT,COMPLETED_AT)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                r.id(),
                r.datasetId(),
                r.tenantId(),
                r.ownerUserId(),
                r.appVersionId(),
                r.metric().name(),
                r.status(),
                r.passRate(),
                JSONUtils.toJsonString(r.results()),
                ts(r.createdAt()),
                r.completedAt() == null ? null : ts(r.completedAt()));
    }

    /**
     * 按标识、租户与属主用户从 {@code AGENT_EVAL_RUN} 查询运行记录，逐条结果从 JSON 列反序列化。
     *
     * @param id 运行记录标识
     * @param tenantId 运行记录所属租户，须与当前租户作用域一致
     * @param ownerUserId 属主用户标识
     * @return 匹配的运行记录；不存在或归属不符时返回空
     */
    @Override
    public Optional<EvalRun> findRun(String id, TenantId tenantId, long ownerUserId) {
        TenantScope.requireMatches(tenantId);
        return jdbc
                .query(
                        "SELECT * FROM AGENT_EVAL_RUN WHERE ID=? AND TENANT_ID=? AND"
                                + " OWNER_USER_ID=?",
                        (rs, n) -> mapRun(rs),
                        id,
                        tenantId.value(),
                        ownerUserId)
                .stream()
                .findFirst();
    }

    private EvalRun mapRun(java.sql.ResultSet rs) throws java.sql.SQLException {
        List<Map<String, Object>> raw =
                JSONUtils.parseObject(
                        rs.getString("RESULTS_JSON"),
                        new TypeReference<List<Map<String, Object>>>() {});
        List<EvalResult> results =
                raw == null
                        ? List.of()
                        : raw.stream()
                                .map(
                                        v ->
                                                new EvalResult(
                                                        String.valueOf(v.get("caseId")),
                                                        EvalMetric.valueOf(
                                                                String.valueOf(v.get("metric"))),
                                                        number(v.get("score")),
                                                        Boolean.TRUE.equals(v.get("passed")),
                                                        String.valueOf(
                                                                v.getOrDefault("detail", ""))))
                                .toList();
        return new EvalRun(
                rs.getString("ID"),
                rs.getString("DATASET_ID"),
                rs.getLong("TENANT_ID"),
                rs.getLong("OWNER_USER_ID"),
                rs.getString("APP_VERSION_ID"),
                EvalMetric.valueOf(rs.getString("METRIC")),
                rs.getString("STATUS"),
                rs.getDouble("PASS_RATE"),
                results,
                rs.getTimestamp("CREATED_AT").toInstant(),
                rs.getTimestamp("COMPLETED_AT") == null
                        ? null
                        : rs.getTimestamp("COMPLETED_AT").toInstant());
    }

    private Map<String, Object> parseMap(String value) {
        return value == null || value.isBlank() ? Map.of() : JSONUtils.parseMap(value);
    }

    /** 结果分数映射：不可用结果的分数为 {@code null}，原样保留不折算为 0。 */
    private Double number(Object value) {
        if (value == null) return null;
        return value instanceof Number n
                ? n.doubleValue()
                : Double.parseDouble(String.valueOf(value));
    }

    private static Timestamp ts(java.time.Instant value) {
        return Timestamp.from(value == null ? java.time.Instant.now() : value);
    }

    private static void requireTenant(long tenantId) {
        TenantScope.requireMatches(new TenantId(tenantId));
    }
}
