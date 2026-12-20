package com.shiyu.ai.agent.implementation.evaluation.port;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalCase;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalDataset;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalRun;

import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;
import java.util.Optional;

/**
 * 评测数据集、用例与运行记录的存储端口。实现须按租户隔离，数据集与运行记录还须按属主用户隔离，
 * 跨租户或跨用户的记录视为不存在。
 */
public interface EvaluationRepository {
    /**
     * 新增一个评测数据集（标识由调用方生成），不做更新；标识重复时实现应拒绝。
     *
     * @param dataset 待保存的数据集，含租户与属主用户
     */
    void insertDataset(EvalDataset dataset);

    /**
     * 按标识、租户与属主用户查询数据集，三者须同时匹配。
     *
     * @param id 数据集标识
     * @param tenantId 数据集所属租户
     * @param ownerUserId 数据集属主用户标识
     * @return 匹配的数据集；不存在或归属不符时返回空
     */
    Optional<EvalDataset> findDataset(String id, TenantId tenantId, long ownerUserId);

    /**
     * 向数据集追加一条评测用例；数据集存在性与归属由调用方先行校验。
     *
     * @param evalCase 待保存的用例，含所属数据集与租户
     */
    void insertCase(EvalCase evalCase);

    /**
     * 列出某数据集在该租户下的全部用例，无分页。
     *
     * @param datasetId 数据集标识
     * @param tenantId 用例所属租户
     * @return 该数据集的用例列表；无用例时返回空列表
     */
    List<EvalCase> listCases(String datasetId, TenantId tenantId);

    /**
     * 新增一次评测运行记录，逐条打分结果随记录一并保存，不做更新。
     *
     * @param run 待保存的运行记录，含通过率与逐条结果
     */
    void insertRun(EvalRun run);

    /**
     * 按标识、租户与属主用户查询运行记录，三者须同时匹配。
     *
     * @param id 运行记录标识
     * @param tenantId 运行记录所属租户
     * @param ownerUserId 运行记录属主用户标识
     * @return 匹配的运行记录；不存在或归属不符时返回空
     */
    Optional<EvalRun> findRun(String id, TenantId tenantId, long ownerUserId);
}
