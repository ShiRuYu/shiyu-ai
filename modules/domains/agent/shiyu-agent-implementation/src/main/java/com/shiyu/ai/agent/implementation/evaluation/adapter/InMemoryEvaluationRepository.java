package com.shiyu.ai.agent.implementation.evaluation.adapter;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalCase;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalDataset;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalRun;
import com.shiyu.ai.agent.implementation.evaluation.port.EvaluationRepository;

import com.shiyu.ai.kernel.context.TenantId;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 评测存储的内存实现：数据集、用例、运行记录分别存在三个 {@code ConcurrentHashMap} 中，
 * 进程重启即丢失。查询按租户（数据集与运行还按属主用户）过滤，跨归属视为不存在。
 */
public class InMemoryEvaluationRepository implements EvaluationRepository {
    private final Map<String, EvalDataset> datasets = new ConcurrentHashMap<>();
    private final Map<String, List<EvalCase>> cases = new ConcurrentHashMap<>();
    private final Map<String, EvalRun> runs = new ConcurrentHashMap<>();

    /**
     * 新增数据集，标识已存在时拒绝。
     *
     * @param value 待保存的数据集
     * @throws IllegalStateException 数据集标识已存在时抛出
     */
    @Override
    public void insertDataset(EvalDataset value) {
        if (datasets.putIfAbsent(value.id(), value) != null)
            throw new IllegalStateException("dataset already exists");
    }

    /**
     * 按标识取数据集，再按租户与属主用户过滤。
     *
     * @param id 数据集标识
     * @param tenantId 数据集所属租户，不得为空
     * @param ownerUserId 属主用户标识
     * @return 匹配的数据集；不存在或归属不符时返回空
     */
    @Override
    public Optional<EvalDataset> findDataset(String id, TenantId tenantId, long ownerUserId) {
        long value = requireTenant(tenantId);
        return Optional.ofNullable(datasets.get(id))
                .filter(v -> v.tenantId() == value && v.ownerUserId() == ownerUserId);
    }

    /**
     * 把用例追加到其所属数据集的列表（按数据集标识分组，追加时对该列表加锁）。
     *
     * @param value 待保存的用例
     */
    @Override
    public void insertCase(EvalCase value) {
        List<EvalCase> datasetCases =
                cases.computeIfAbsent(value.datasetId(), ignored -> new ArrayList<>());
        synchronized (datasetCases) {
            datasetCases.add(value);
        }
    }

    /**
     * 取数据集用例列表的快照，再按租户过滤返回。
     *
     * @param datasetId 数据集标识
     * @param tenantId 用例所属租户，不得为空
     * @return 该租户下该数据集的用例列表；无用例时返回空列表
     */
    @Override
    public List<EvalCase> listCases(String datasetId, TenantId tenantId) {
        long value = requireTenant(tenantId);
        List<EvalCase> datasetCases = cases.get(datasetId);
        if (datasetCases == null) return List.of();
        List<EvalCase> snapshot;
        synchronized (datasetCases) {
            snapshot = new ArrayList<>(datasetCases);
        }
        return snapshot.stream().filter(v -> v.tenantId() == value).toList();
    }

    /**
     * 新增运行记录，标识已存在时拒绝。
     *
     * @param value 待保存的运行记录，逐条结果随记录保存在内存中
     * @throws IllegalStateException 运行记录标识已存在时抛出
     */
    @Override
    public void insertRun(EvalRun value) {
        if (runs.putIfAbsent(value.id(), value) != null) {
            throw new IllegalStateException("evaluation run already exists");
        }
    }

    /**
     * 按标识取运行记录，再按租户与属主用户过滤。
     *
     * @param id 运行记录标识
     * @param tenantId 运行记录所属租户，不得为空
     * @param ownerUserId 属主用户标识
     * @return 匹配的运行记录；不存在或归属不符时返回空
     */
    @Override
    public Optional<EvalRun> findRun(String id, TenantId tenantId, long ownerUserId) {
        long value = requireTenant(tenantId);
        return Optional.ofNullable(runs.get(id))
                .filter(v -> v.tenantId() == value && v.ownerUserId() == ownerUserId);
    }

    private static long requireTenant(TenantId tenantId) {
        return java.util.Objects.requireNonNull(tenantId, "tenantId must not be null").value();
    }
}
