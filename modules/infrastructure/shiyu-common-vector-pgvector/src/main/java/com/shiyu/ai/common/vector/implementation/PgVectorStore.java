package com.shiyu.ai.common.vector.implementation;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.model.VectorRecord;
import com.shiyu.ai.common.vector.model.VectorSearchRequest;
import com.shiyu.ai.common.vector.model.VectorSearchType;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

import javax.sql.DataSource;

/**
 * 在 PostgreSQL 中持久化 namespace 隔离的向量，提供统一余弦分数和精确/近似检索。
 *
 * <p>构造只做参数校验、不访问数据库；表结构 DDL（扩展校验、建表、按维度建 HNSW 索引）
 * 在 {@link #init()} 时一次性执行——同一 DataSource + 维度在 JVM 内只跑一次，
 * 首次读写也会自动触发 init。{@link #rebuild()}（drop 路径）不触发 init：
 * 表不存在视为已删除，不为删数据先建表。
 */
public final class PgVectorStore implements VectorStore {

    /** 访问 PostgreSQL 的 JdbcTemplate。 */
    private final JdbcTemplate jdbc;
    /** 数据隔离命名空间，对应表内 {@code vector_namespace} 列。 */
    private final String namespace;
    /** 向量维度（1~16000），写入与检索均严格校验。 */
    private final int dimension;
    /** 将 ANN 扫描设置限制在当前事务，避免污染连接池中的后续请求。 */
    private final TransactionTemplate transactions;
    /**
     * DDL 专用事务模板（REQUIRES_NEW）：挂起调用方外层事务，在独立连接/事务中执行并提交，
     * 避免 DDL 加入外层事务后被其回滚、而静态登记却已标记完成，导致表永久不存在。
     */
    private final TransactionTemplate schemaTransactions;
    /** 本实例绑定的数据源，作为一次性 DDL 的静态登记键。 */
    private final DataSource dataSource;
    /** 本实例是否已完成初始化（一次性 DDL + 本命名空间维度校验）；失败时保持 false 以便重试。 */
    private volatile boolean initialized;

    /** 串行化静态一次性 DDL 登记与执行，避免同 JVM 内并发重复建表/建索引。 */
    private static final Object SCHEMA_INIT_LOCK = new Object();
    /**
     * 已完成 DDL 的（DataSource → 维度集合）登记。弱键：DataSource 被回收后登记随之消失，
     * 不泄漏连接池引用。注意外部手工 DROP 表后登记仍在，后续操作会以表不存在报错，
     * 需重启或换 DataSource 才会重新建表（与原构造期每次 IF NOT EXISTS 的自愈行为不同）。
     */
    private static final Map<DataSource, Set<Integer>> INITIALIZED_SCHEMAS = new WeakHashMap<>();

    /**
     * 绑定命名空间与维度，只做参数校验，不访问数据库、不跑 DDL；
     * 表结构初始化见 {@link #init()}（首次读写时自动触发）。
     *
     * @param jdbc PostgreSQL 的 JdbcTemplate，不可为 null 且须带 DataSource。
     * @param namespace 命名空间，不可为空。
     * @param dimension 向量维度，须在 1~16000 之间。
     */
    public PgVectorStore(JdbcTemplate jdbc, String namespace, int dimension) {
        this.jdbc = Objects.requireNonNull(jdbc, "JdbcTemplate must not be null");
        if (namespace == null || namespace.isBlank()) {
            throw new IllegalArgumentException("Vector store namespace must not be blank");
        }
        if (dimension <= 0 || dimension > 16000) {
            throw new IllegalArgumentException("Vector dimension must be between 1 and 16000");
        }
        this.namespace = namespace;
        this.dimension = dimension;
        this.dataSource =
                Objects.requireNonNull(jdbc.getDataSource(), "DataSource must not be null");
        DataSourceTransactionManager transactionManager =
                new DataSourceTransactionManager(dataSource);
        this.transactions = new TransactionTemplate(transactionManager);
        this.schemaTransactions = new TransactionTemplate(transactionManager);
        // DDL 必须独立提交：若加入调用方外层事务，外层回滚会撤销建表/建索引，
        // 而 initializeSchemaOnce 的静态登记已在外层提交前写入，之后永不重试。
        this.schemaTransactions.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 显式初始化：校验 pgvector 扩展存在，建表（不存在时），维度不大于 2000 时
     * 建 HNSW 余弦索引，并检查该命名空间已有数据维度一致。DDL 部分同一
     * DataSource + 维度在 JVM 内只执行一次（静态登记），命名空间维度校验每实例执行一次；
     * 重复调用无操作，初始化失败不登记、后续调用可重试。DDL 在独立事务（REQUIRES_NEW，
     * 不加入调用方外层事务）内以 advisory lock 串行化，避免跨进程并发建表/建索引冲突，
     * 且静态登记只在该独立事务提交后写入：外层事务回滚不会撤销已提交的 DDL，
     * DDL 本身失败/回滚则不登记、后续 init 可重试。provider/factory 打开时调用本方法保持
     * fail-fast；直接构造的实例在首次读写时自动调用。
     */
    public void init() {
        if (initialized) {
            return;
        }
        synchronized (this) {
            if (initialized) {
                return;
            }
            initializeSchemaOnce();
            validateNamespaceDimension();
            initialized = true;
        }
    }

    /**
     * 同一 DataSource + 维度只跑一次 DDL；失败不登记，下次 init 重试。
     *
     * <p>DDL 经 {@link #schemaTransactions}（REQUIRES_NEW）在独立连接上执行，
     * {@code executeWithoutResult} 返回即该独立事务已提交，此时才写入静态登记；
     * 执行或提交失败都会抛异常且不登记（DDL 均为 IF NOT EXISTS，重试幂等）。
     * 调用方外层事务之后的提交/回滚不影响已提交的 DDL 与登记的一致性。
     * 注意独立事务需要连接池能再借出一条连接：外层事务已占满连接池时 init 会等待/超时，
     * 失败后不登记、仍可重试。
     */
    private void initializeSchemaOnce() {
        synchronized (SCHEMA_INIT_LOCK) {
            Set<Integer> dimensions = INITIALIZED_SCHEMAS.get(dataSource);
            if (dimensions != null && dimensions.contains(dimension)) {
                return;
            }
            schemaTransactions.executeWithoutResult(
                    status -> {
                        // IF NOT EXISTS 本身不能消除并发创建表或索引时的系统目录竞争。
                        jdbc.execute("SELECT pg_advisory_xact_lock(746821044, 5)");
                        initializeSchema();
                    });
            // 仅在独立事务提交成功后登记，绝不在提交前预登记。
            INITIALIZED_SCHEMAS
                    .computeIfAbsent(dataSource, key -> new HashSet<>())
                    .add(dimension);
        }
    }

    /** 检查本命名空间已有数据的维度与本实例一致，不一致时拒绝打开以免串写。 */
    private void validateNamespaceDimension() {
        Integer mismatched =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM shiyu_vector_item WHERE vector_namespace = ? "
                                + "AND (dimension <> ? OR vector_dims(embedding::vector) <> ?)",
                        Integer.class,
                        namespace,
                        dimension,
                        dimension);
        if (mismatched != null && mismatched > 0) {
            throw new IllegalStateException(
                    "Vector dimension mismatch in namespace "
                            + namespace
                            + ": expected "
                            + dimension);
        }
    }

    /**
     * 返回后端类型标识。
     *
     * @return 固定为 {@code pgvector}。
     */
    @Override
    public String type() {
        return "pgvector";
    }

    /**
     * 按（命名空间, id）插入或覆盖一条记录，元数据以 jsonb 保存（null 视为空对象），并刷新更新时间。
     *
     * @param record 向量记录，不可为 null，向量长度须等于维度。
     */
    @Override
    public void upsert(VectorRecord record) {
        Objects.requireNonNull(record, "Vector record must not be null");
        validateVector(record.vector());
        init();
        String metadata =
                JSONUtils.toJsonString(record.metadata() == null ? Map.of() : record.metadata());
        jdbc.update(
                """
                INSERT INTO shiyu_vector_item
                    (vector_namespace, vector_id, dimension, embedding, metadata, updated_at)
                VALUES (?, ?, ?, CAST(? AS %s), CAST(? AS jsonb), CURRENT_TIMESTAMP)
                ON CONFLICT (vector_namespace, vector_id) DO UPDATE SET
                    dimension = EXCLUDED.dimension,
                    embedding = EXCLUDED.embedding,
                    metadata = EXCLUDED.metadata,
                    updated_at = CURRENT_TIMESTAMP
                """
                        .formatted(vectorType()),
                namespace,
                record.id(),
                dimension,
                literal(record.vector()),
                metadata);
    }

    /**
     * 以默认请求（minScore=0、不过滤、ANN）检索。
     *
     * @param queryVector 查询向量，长度须等于维度。
     * @param topK 最多返回条数；不大于 0 时返回空列表。
     * @return 按余弦分数降序的记录，分数（0~1）写入元数据 {@code _score}。
     */
    @Override
    public List<VectorRecord> search(float[] queryVector, int topK) {
        return search(VectorSearchRequest.builder().queryVector(queryVector).topK(topK).build());
    }

    /**
     * 在本命名空间内按余弦距离检索：元数据条件以 jsonb 等值过滤（null 值匹配缺失或 JSON null），
     * 分数 {@code (1-余弦距离)/2} 须达到 minScore。ANN 且维度不大于 2000 时走 HNSW 索引并在事务内
     * 设置 iterative scan，结果不足 topK 时自动以 EXACT 精确补查；维度大于 2000 或 EXACT 时精确扫描排序。
     *
     * @param request 检索请求，不可为 null。
     * @return 按分数降序的记录列表，分数写入元数据 {@code _score}。
     */
    @Override
    public List<VectorRecord> search(VectorSearchRequest request) {
        Objects.requireNonNull(request, "Vector search request must not be null");
        validateVector(request.getQueryVector());
        if (request.getTopK() <= 0) return List.of();
        init();

        String vectorType = vectorType();
        String vectorColumn = "embedding::" + vectorType;
        StringBuilder sql =
                new StringBuilder(
                        "SELECT vector_id, embedding::text AS embedding_text, metadata::text AS"
                                + " metadata_text, 1 - ("
                                + vectorColumn
                                + " <=> CAST(? AS "
                                + vectorType
                                + ")) / 2.0 AS score FROM shiyu_vector_item WHERE vector_namespace = ?"
                                + " AND dimension = " + dimension
                                + " AND vector_dims(embedding::vector) = " + dimension);
        List<Object> arguments =
                new ArrayList<>(List.of(literal(request.getQueryVector()), namespace));
        appendMetadataFilters(sql, arguments, request.getFilter());
        sql.append(" AND 1 - (")
                .append(vectorColumn)
                .append(" <=> CAST(? AS ")
                .append(vectorType)
                .append(")) / 2.0 >= ?");
        arguments.add(literal(request.getQueryVector()));
        arguments.add(request.getMinScore());
        if (request.getSearchType() == VectorSearchType.EXACT) {
            sql.append(" ORDER BY score DESC");
        } else {
            sql.append(" ORDER BY ")
                    .append(vectorColumn)
                    .append(" <=> CAST(? AS ")
                    .append(vectorType)
                    .append(")");
            arguments.add(literal(request.getQueryVector()));
        }
        sql.append(" LIMIT ?");
        arguments.add(request.getTopK());

        if (request.getSearchType() == VectorSearchType.ANN && dimension <= 2000) {
            List<VectorRecord> matches = transactions.execute(status -> {
                jdbc.execute("SET LOCAL hnsw.iterative_scan = strict_order");
                return query(sql.toString(), arguments);
            });
            if (matches.size() < request.getTopK()) {
                // namespace/元数据过滤可能耗尽 ANN 候选；精确补查避免已有数据返回空结果。
                return search(VectorSearchRequest.builder()
                        .queryVector(request.getQueryVector()).topK(request.getTopK())
                        .minScore(request.getMinScore()).filter(request.getFilter())
                        .searchType(VectorSearchType.EXACT).build());
            }
            return matches;
        }
        return query(sql.toString(), arguments);
    }

    private List<VectorRecord> query(String sql, List<Object> arguments) {
        return jdbc.query(
                sql,
                statement -> {
                    for (int i = 0; i < arguments.size(); i++) {
                        statement.setObject(i + 1, arguments.get(i));
                    }
                },
                (resultSet, rowNum) -> {
                    Map<String, Object> metadata =
                            parseMetadata(resultSet.getString("metadata_text"));
                    metadata.put("_score", resultSet.getDouble("score"));
                    return new VectorRecord(
                            resultSet.getString("vector_id"),
                            parseVector(resultSet.getString("embedding_text")),
                            metadata);
                });
    }

    /**
     * 删除本命名空间下指定 id 的记录，不存在时无操作。
     *
     * @param id 记录 id。
     */
    @Override
    public void delete(String id) {
        init();
        jdbc.update(
                "DELETE FROM shiyu_vector_item WHERE vector_namespace = ? AND vector_id = ?",
                namespace,
                id);
    }

    /**
     * 删除本命名空间的全部记录（不删表与索引，其他命名空间不受影响）。
     * 本方法是 drop 路径：不触发 {@link #init()}、不先建表，表不存在
     * （SQLState 42P01）视为已删除直接返回；其余数据库故障照常上抛。
     * 不改变本实例的初始化状态，之后读写仍会按需 init。
     */
    @Override
    public void rebuild() {
        try {
            jdbc.update("DELETE FROM shiyu_vector_item WHERE vector_namespace = ?", namespace);
        } catch (DataAccessException exception) {
            if (!isUndefinedTable(exception)) {
                throw exception;
            }
        }
    }

    /** 判断异常链中是否有 PostgreSQL 的 undefined_table（42P01）。 */
    private static boolean isUndefinedTable(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sqlException
                    && "42P01".equals(sqlException.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 统计本命名空间的记录数。
     *
     * @return 记录条数（不限维度，与 {@link #count(Map)} 的维度限定不同）。
     */
    @Override
    public int size() {
        init();
        Integer count =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM shiyu_vector_item WHERE vector_namespace = ?",
                        Integer.class,
                        namespace);
        return count == null ? 0 : count;
    }

    @Override
    public int count(Map<String, Object> filter) {
        init();
        StringBuilder sql =
                new StringBuilder(
                        "SELECT COUNT(*) FROM shiyu_vector_item WHERE vector_namespace = ? AND dimension = ?");
        List<Object> arguments = new ArrayList<>(List.of(namespace, dimension));
        Map<String, Object> filters = filter == null ? Map.of() : filter;
        appendMetadataFilters(sql, arguments, filters);
        Integer count =
                jdbc.queryForObject(
                        sql.toString(), Integer.class, arguments.toArray(new Object[0]));
        return count == null ? 0 : count;
    }

    private void appendMetadataFilters(
            StringBuilder sql, List<Object> arguments, Map<String, Object> filters) {
        for (Map.Entry<String, Object> entry : filters.entrySet()) {
            if (entry.getValue() == null) {
                sql.append(
                        " AND (metadata -> ? = 'null'::jsonb OR NOT jsonb_exists(metadata, ?))");
                arguments.add(entry.getKey());
                arguments.add(entry.getKey());
            } else {
                sql.append(" AND metadata -> ? = CAST(? AS jsonb)");
                arguments.add(entry.getKey());
                arguments.add(JSONUtils.toJsonString(entry.getValue()));
            }
        }
    }

    private void initializeSchema() {
        Boolean extensionPresent =
                jdbc.queryForObject(
                        "SELECT EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'vector')",
                        Boolean.class);
        if (!Boolean.TRUE.equals(extensionPresent)) {
            throw new IllegalStateException(
                    "PostgreSQL extension 'vector' is required; install pgvector before startup");
        }
        jdbc.execute(
                """
                CREATE TABLE IF NOT EXISTS shiyu_vector_item (
                    vector_namespace VARCHAR(512) NOT NULL,
                    vector_id VARCHAR(512) NOT NULL,
                    dimension INTEGER NOT NULL,
                    embedding vector NOT NULL,
                    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (vector_namespace, vector_id)
                )
                """);
        // vector 的 HNSW 索引最多支持 2000 维；更高维度保留原始精度并使用精确扫描。
        if (dimension > 2000) return;
        String indexName = "shiyu_vector_item_embedding_d" + dimension;
        jdbc.execute(
                "CREATE INDEX IF NOT EXISTS "
                        + indexName
                        + " ON shiyu_vector_item USING hnsw ((embedding::vector("
                        + dimension
                        + ")) vector_cosine_ops)"
                        + " WHERE dimension = "
                        + dimension
                        + " AND vector_dims(embedding::vector) = "
                        + dimension);
    }

    private void validateVector(float[] vector) {
        if (vector == null || vector.length != dimension) {
            throw new IllegalArgumentException(
                    "Vector dimension mismatch: expected "
                            + dimension
                            + ", actual "
                            + (vector == null ? 0 : vector.length));
        }
    }

    private String literal(float[] vector) {
        validateVector(vector);
        StringBuilder value = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) value.append(',');
            value.append(Float.toString(vector[i]));
        }
        return value.append(']').toString();
    }

    private String vectorType() {
        return "vector(" + dimension + ")";
    }

    private float[] parseVector(String value) {
        if (value == null || value.length() < 2) return new float[0];
        String body = value.substring(1, value.length() - 1).trim();
        if (body.isEmpty()) return new float[0];
        String[] parts = body.split(",");
        float[] vector = new float[parts.length];
        for (int i = 0; i < parts.length; i++) vector[i] = Float.parseFloat(parts[i].trim());
        return vector;
    }

    private Map<String, Object> parseMetadata(String value) {
        if (value == null || value.isBlank()) return new LinkedHashMap<>();
        Map<String, Object> parsed = JSONUtils.parseMap(value);
        return parsed == null ? new LinkedHashMap<>() : new LinkedHashMap<>(parsed);
    }
}
