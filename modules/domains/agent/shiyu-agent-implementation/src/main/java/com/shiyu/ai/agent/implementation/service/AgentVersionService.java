package com.shiyu.ai.agent.implementation.service;

import com.shiyu.ai.agent.implementation.request.VersionRequest;
import com.shiyu.ai.agent.implementation.vo.AgentVersionDetailVO;
import com.shiyu.ai.agent.implementation.vo.AgentVersionVO;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * Agent 版本生命周期服务：版本查询、创建、更新、删除、发布、归档、激活与复制。
 *
 * <p>图配置与画布编辑见 {@link AgentGraphEditService}。
 */
public interface AgentVersionService {

    // ========== 版本基础 CRUD ==========

    /**
     * 列出某 Agent 的全部版本（草稿、已发布、已归档均含），不含图与画布配置。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @return 版本列表项（含状态码与状态描述）；无版本时为空列表
     */
    List<AgentVersionVO> getVersions(ActorContext actor, String agentId);

    /**
     * 读取单个版本详情，含解析后的图配置与画布配置原文；版本不存在或不属于该 Agent 时返回 null。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识，须与版本所属 Agent 一致
     * @param versionId 版本主键
     * @return 版本详情，图配置解析失败时其中的图视图为空
     */
    AgentVersionDetailVO getVersionDetail(ActorContext actor, String agentId, Long versionId);

    /**
     * 为 Agent 新建草稿版本：Agent 不存在或版本号重复时抛错；request 带 copyFromVersionId 时
     * 复制源版本的图与画布配置，源版本须属于同一 Agent。事务内落库并失效运行时缓存。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param request 新版本号、描述与可选的复制源版本主键
     * @return 新建的草稿版本列表项
     */
    AgentVersionVO createVersion(ActorContext actor, String agentId, VersionRequest request);

    /**
     * 仅修改版本描述（request.description 非空时才覆盖）并刷新更新时间，不改状态与图配置；
     * 版本不存在或不属于该 Agent 时抛错。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param versionId 版本主键
     * @param request 仅 description 生效，其余字段忽略
     * @return 修改后的版本列表项
     */
    AgentVersionVO updateVersion(
            ActorContext actor, String agentId, Long versionId, VersionRequest request);

    /**
     * 删除草稿版本并失效运行时缓存；版本不存在或不属于该 Agent 时静默返回，
     * 非草稿（已发布或已归档）抛错，须先归档而非删除。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param versionId 版本主键
     */
    void deleteVersion(ActorContext actor, String agentId, Long versionId);

    // ========== 版本生命周期 ==========

    /**
     * 发布草稿版本：要求图配置非空、为合法 JSON 且通过图结构校验，通过后状态置为已发布
     * 并失效运行时缓存；非草稿或图无效时抛错。发布不改变 Agent 当前版本，激活另行调用。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param versionId 版本主键
     */
    void publishVersion(ActorContext actor, String agentId, Long versionId);

    /**
     * 归档版本：已归档时抛错；该版本正是 Agent 当前激活版本时抛错，须先切换到其他版本。
     * 归档后失效运行时缓存。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param versionId 版本主键
     */
    void archiveVersion(ActorContext actor, String agentId, Long versionId);

    /**
     * 把已发布版本设为 Agent 当前版本：要求状态为已发布且图配置结构有效，
     * 更新 Agent 定义的 currentVersion 后失效运行时缓存，使后续执行加载新版本。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param versionId 版本主键
     */
    void activateVersion(ActorContext actor, String agentId, Long versionId);

    /**
     * 复制出新草稿版本，等价于带 copyFromVersionId 的 createVersion：新版本号不得重复，
     * 图与画布配置取自源版本。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param request 新版本号、描述与复制源版本主键 copyFromVersionId
     * @return 复制出的草稿版本列表项
     */
    AgentVersionVO copyVersion(ActorContext actor, String agentId, VersionRequest request);
}
