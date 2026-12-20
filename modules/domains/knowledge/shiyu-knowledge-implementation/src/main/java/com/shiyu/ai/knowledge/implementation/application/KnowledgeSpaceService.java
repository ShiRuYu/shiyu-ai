package com.shiyu.ai.knowledge.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.KnowledgeTenantProvisioning;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 定义知识空间应用服务，负责当前租户的空间初始化、CRUD、成员授权和空间级访问校验。
 */
public interface KnowledgeSpaceService extends KnowledgeTenantProvisioning {

    /**
     * 确保当前租户存在默认知识空间并返回其视图。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @return 当前租户的默认知识空间；初始化后仍不存在时由实现抛出业务异常。
     */
    SpaceView ensureDefaultSpace(ActorContext actor);

    /**
     * 为指定租户创建默认知识空间及其初始配置。
     *
     * @param tenantId 当前操作涉及的租户标识。
     */
    @Override
    void initializeTenantDefaults(com.shiyu.ai.kernel.context.TenantId tenantId);

    /**
     * 查询当前租户可访问的知识空间详情。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param id 知识空间 ID。
     * @return 知识空间详情；目标不存在或当前主体无权访问时由实现抛出业务异常。
     */
    SpaceView get(ActorContext actor, Long id);

    /**
     * 查询知识空间配置的难度量表及其等级定义。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param spaceId 知识空间 ID。
     * @return 当前空间绑定的难度量表及等级列表。
     */
    DifficultyScaleView difficultyScale(ActorContext actor, Long spaceId);

    /**
     * 按名称关键字分页查询当前租户可访问的知识空间。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param pageNum 页码，从 1 开始。
     * @param pageSize 每页返回的数据数量。
     * @param keyword 可选的空间名称或编码关键字。
     * @return 当前页空间视图及总记录数。
     */
    PageData<SpaceView> page(ActorContext actor, int pageNum, int pageSize, String keyword);

    /**
     * 按名称和领域编码分页查询当前租户可访问的知识空间。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param pageNum 页码，从 1 开始。
     * @param pageSize 每页返回的数据数量。
     * @param keyword 可选的空间名称或编码关键字。
     * @param domainCode 可选的领域编码。
     * @return 当前页空间视图及总记录数。
     */
    PageData<SpaceView> page(
            ActorContext actor, int pageNum, int pageSize, String keyword, String domainCode);

    /**
     * 创建知识空间：编码在租户内唯一（规范化为小写并替换非法字符），未填的访问/审核/绑定模式与分块参
     * 数取默认值，创建者自动成为该空间 ADMIN 成员，并写入审计日志。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param request 空间定义：编码、名称、领域编码、访问/审核/绑定模式、难度量表与嵌入/重排/分块配置
     * @return 新建空间的视图
     */
    SpaceView create(ActorContext actor, CreateSpaceRequest request);

    /**
     * 更新空间配置，要求 ADMIN 权限；请求中为空的字段保持原值，枚举类字段校验合法取值后规范化为大写
     * ，并写入审计日志。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 空间标识
     * @param request 待更新字段：名称、描述、领域编码、访问/审核/绑定模式、量表、嵌入/重排/分块配置
     * 与状态
     * @return 更新后的空间视图
     */
    SpaceView update(ActorContext actor, Long id, UpdateSpaceRequest request);

    /**
     * 删除知识空间，要求 ADMIN 权限；默认空间与仍含知识点/文档的空间拒绝删除。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 空间标识
     */
    void delete(ActorContext actor, Long id);

    /**
     * 列出空间的成员授权，要求 ADMIN 权限。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param spaceId 知识空间标识
     * @return 成员列表，每项含授权主体类型（USER/ROLE）、主体标识与空间角色
     */
    List<MemberView> members(ActorContext actor, Long spaceId);

    /**
     * 全量替换空间成员授权，要求 ADMIN 权限；主体类型仅 USER/ROLE，角色须为合法 SpaceRole，且替换后
     * 至少保留一名 ADMIN，否则拒绝；成功后写入审计日志。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param spaceId 知识空间标识
     * @param members 替换后的成员列表，为空视为清空并因无管理员被拒绝
     */
    void replaceMembers(ActorContext actor, Long spaceId, List<MemberRequest> members);

    /**
     * 校验操作者对空间的最低角色：平台管理员直接放行；TENANT 访问模式的空间对租户内成员开放 VIEWER；
     * 其余情况按用户或当前角色的成员授权判断，角色等级须不低于 minimumRole。空间不存在或无权时抛业务
     * 异常。
     *
     * @param spaceId 知识空间标识
     * @param minimumRole 要求的最低空间角色（VIEWER<REVIEWER<EDITOR<ADMIN）
     * @param context 操作者上下文，含租户、用户、当前角色与平台管理员标记
     */
    void requireAccess(Long spaceId, SpaceRole minimumRole, ActorContext context);

    /**
     * 列出当前租户内操作者可查看（VIEWER）的全部启用空间，无权空间被过滤掉。
     *
     * @param context 操作者上下文，含租户与用户身份
     * @return 可访问空间的视图列表
     */
    List<SpaceView> accessibleSpaces(ActorContext context);

    /**
     * 求操作者可查看（VIEWER）的空间标识集合，供分页查询在数据库层按集合过滤：
     * 平台管理员返回 null 表示不限定；其余为 TENANT 模式空间与成员授权空间的并集，
     * 无可见空间时为空列表。
     *
     * @param context 操作者上下文，含租户、用户、当前角色与平台管理员标记
     * @return 可见空间标识列表；平台管理员为 null
     */
    List<Long> visibleSpaceIds(ActorContext context);

    /**
     * 空间角色等级：VIEWER(1) 查看、REVIEWER(2) 审核、EDITOR(3) 编辑、ADMIN(4) 管理，高等级覆盖低等
     * 级权限。
     */
    enum SpaceRole {
        VIEWER(1),
        REVIEWER(2),
        EDITOR(3),
        ADMIN(4);

        /**
         * 角色等级数值，越大权限越高，用于 includes 的覆盖判断。
         */
        private final int rank;

        SpaceRole(int rank) {
            this.rank = rank;
        }

        /**
         * 判断本角色等级是否覆盖所要求角色，即 rank 不低于 required 的 rank。
         *
         * @param required 要求的最低角色
         * @return 覆盖时为 true
         */
        public boolean includes(SpaceRole required) {
            return rank >= required.rank;
        }
    }

    /**
     * 空间视图：标识、编码与领域、名称描述、访问/审核/绑定模式、难度量表、嵌入/重排/分块配置、活动索
     * 引版本、状态与时间戳。
     */
    record SpaceView(
            Long id,
            String code,
            String domainCode,
            String name,
            String description,
            String accessMode,
            String reviewMode,
            String bindingMode,
            Long difficultyScaleId,
            String embeddingProfile,
            String rerankProfile,
            String chunkStrategy,
            Integer chunkSize,
            Integer chunkOverlap,
            Long activeIndexVersion,
            Integer status,
            LocalDateTime createTime,
            LocalDateTime updateTime) {}

    /**
     * 空间成员视图：授权记录标识、空间标识、主体类型（USER/ROLE）、主体标识与空间角色。
     */
    record MemberView(
            Long id, Long spaceId, String principalType, Long principalId, String spaceRole) {}

    /**
     * 难度量表视图：量表标识、编码、名称描述、等级数与各等级定义。
     */
    record DifficultyScaleView(
            Long id,
            String code,
            String name,
            String description,
            Integer levelCount,
            List<DifficultyLevelView> levels) {}

    /**
     * 难度等级定义：等级数值、标签与说明。
     */
    record DifficultyLevelView(Integer level, String label, String description) {}

    /**
     * 创建空间请求：编码与名称必填，领域、访问/审核/绑定模式、量表与嵌入/重排/分块参数可选（分块大小
     * 100~4000、重叠 0~1000）。
     */
    record CreateSpaceRequest(
            @NotBlank String code,
            @NotBlank String name,
            String domainCode,
            String description,
            String accessMode,
            String reviewMode,
            String bindingMode,
            Long difficultyScaleId,
            String embeddingProfile,
            String rerankProfile,
            String chunkStrategy,
            @Min(100) @Max(4000) Integer chunkSize,
            @Min(0) @Max(1000) Integer chunkOverlap) {}


    /**
     * 封装知识空间更新所需的名称、访问策略、索引策略和状态。
     */
    record UpdateSpaceRequest(
            String name,
            String description,
            String domainCode,
            String accessMode,
            String reviewMode,
            String bindingMode,
            Long difficultyScaleId,
            String embeddingProfile,
            String rerankProfile,
            String chunkStrategy,
            @Min(100) @Max(4000) Integer chunkSize,
            @Min(0) @Max(1000) Integer chunkOverlap,
            Integer status) {}

    /**
     * 成员授权请求项：主体类型（USER/ROLE）、主体标识与空间角色，均必填。
     */
    record MemberRequest(
            @NotBlank String principalType,
            @NotNull Long principalId,
            @NotBlank String spaceRole) {}
}
