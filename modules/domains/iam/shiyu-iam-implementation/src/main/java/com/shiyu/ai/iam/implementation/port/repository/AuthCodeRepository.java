package com.shiyu.ai.iam.implementation.port.repository;

import com.shiyu.ai.iam.implementation.domain.model.AuthCodeBO;
import com.shiyu.ai.iam.implementation.domain.model.RoleScopeAuthCodeBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantAuthCodeBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 权限码仓储：权限码本身是全局定义，可用范围由租户-权限码关联决定，授予关系由角色-权限码关联维护。
 * 带 tenantId 的方法要求其非空，且与已绑定的租户上下文一致。
 */
public interface AuthCodeRepository {
    /**
     * 查询对该租户可用的权限码：先取 status=1 的租户-权限码关联，
     * 再取其中启用（status=1）且未删除（delFlag=0）的权限码；无显式排序。
     *
     * @param tenantId 租户标识，必填
     * @return 权限码列表；该租户无启用关联时返回空列表
     */
    List<AuthCodeBO> selectByTenantId(TenantId tenantId);

    /**
     * 查询指定角色在该租户下被授予的权限码：先取启用（status=1）且未删除的角色-权限码关联，
     * 再取其中启用且未删除的权限码。
     *
     * @param roleId 角色标识
     * @param tenantId 租户标识，必填
     * @return 权限码列表；角色在该租户下无启用关联时返回空列表
     */
    List<AuthCodeBO> selectByRoleIdAndTenantId(Long roleId, TenantId tenantId);

    /**
     * 按主键查询权限码，不做租户、状态或删除标记过滤。
     *
     * @param id 权限码标识
     * @return 权限码；不存在时返回 null
     */
    AuthCodeBO selectById(Long id);

    /**
     * 插入一条全局权限码（选择性插入，null 字段走数据库默认值）。
     *
     * @param code 待插入的权限码，含 code、name 等字段
     * @return 插入后的权限码，含回填的主键
     */
    AuthCodeBO insert(AuthCodeBO code);

    /**
     * 按 code.id 更新权限码一行，不做租户过滤，也不校验该行是否存在。
     *
     * @param code 待更新的权限码，id 必填
     */
    void update(AuthCodeBO code);

    /**
     * 全局查重：未删除（delFlag=0）的权限码中是否存在相同 code，不分租户、不看状态。
     *
     * @param code 权限码字符串
     * @param excludeId 排除自身的主键，更新查重时传入；为 null 时不排除
     * @return 存在相同 code 时返回 true
     */
    boolean existsByCode(String code, Long excludeId);

    /**
     * 判断权限码对该租户是否可用，即存在 status=1 的租户-权限码关联；
     * 不校验权限码本身的状态与删除标记。
     *
     * @param authCodeId 权限码标识
     * @param tenantId 租户标识，必填
     * @return 关联存在且启用时返回 true
     */
    boolean isAvailable(Long authCodeId, TenantId tenantId);

    /**
     * 在给定权限码中筛选对该租户可用的：须存在 status=1 的租户-权限码关联，
     * 且权限码本身启用（status=1）且未删除（delFlag=0）；无显式排序。
     *
     * @param ids 待筛选的权限码标识集合；为 null 或空时返回空列表
     * @param tenantId 租户标识，必填
     * @return 可用的权限码列表；无一可用时返回空列表
     */
    List<AuthCodeBO> selectAvailableByIds(List<Long> ids, TenantId tenantId);

    /**
     * 判断权限码是否被任一角色引用：跨租户统计未删除的角色-权限码关联，不看关联状态。
     *
     * @param authCodeId 权限码标识
     * @return 存在未删除的角色关联时返回 true
     */
    boolean hasRoleAssignments(Long authCodeId);

    /**
     * 插入一条租户-权限码关联，使该权限码对该租户可用（选择性插入）。
     *
     * @param assignment 关联对象，含 tenantId、authCodeId 与 status
     */
    void insertTenantCode(TenantAuthCodeBO assignment);

    /**
     * 物理删除该租户与该权限码的关联行，删除后该租户不再可用此权限码。
     *
     * @param tenantId 租户标识，必填
     * @param authCodeId 权限码标识
     */
    void deleteTenantCode(TenantId tenantId, Long authCodeId);

    /**
     * 跨租户统计 status=1 的租户-权限码关联数量。
     *
     * @param authCodeId 权限码标识
     * @return 启用关联的数量，无关联时为 0
     */
    long countActiveTenantLinks(Long authCodeId);

    /**
     * 批量插入角色-权限码关联；assignments 为 null 或空时不做任何事。
     *
     * @param assignments 关联列表，每条含 roleId、authCodeId 及其租户
     */
    void insertRoleAssignments(List<RoleScopeAuthCodeBO> assignments);

    /**
     * 删除指定角色在该租户下的权限码关联。
     *
     * @param roleId 角色标识
     * @param tenantId 租户标识，必填
     * @param authCodeId 权限码标识；非空时只删该权限码的关联，为 null 时删该角色的全部关联
     */
    void deleteRoleAssignments(Long roleId, TenantId tenantId, Long authCodeId);
}
