package com.shiyu.ai.iam.implementation.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 用户账号仓储：分页仅列出在当前租户下有有效角色分配的用户；
 * 按用户名、邮箱或主键的单条查询不带租户条件，供登录与账号校验定位用户。
 */
public interface UserRepository {
    /**
     * 分页查询在指定租户下有启用且未删除角色分配的用户；以用户主键子查询限定范围，
     * 避免同一用户多角色时列表重复、总数虚高。
     *
     * @param tenantId 当前租户，决定可见用户范围
     * @param pageNo 页码，从 1 开始；与 pageSize 任一为 null 时不分页
     * @param pageSize 每页条数；与 pageNo 任一为 null 时不分页
     * @param username 用户名模糊匹配条件，非空时才生效
     * @return total 为符合条件的总数，items 为当前页（未分页时为全部）用户列表
     */
    PageData<UserBO> selectPage(
            TenantId tenantId, Number pageNo, Number pageSize, String username);

    /**
     * 按用户名精确查询用户，不校验账号状态与删除标记，也不带租户条件。
     *
     * @param username 登录用户名
     * @return 用户信息；不存在时返回 null
     */
    UserBO selectByUsername(String username);

    /**
     * 按主键查询用户，不带租户与账号状态条件。
     *
     * @param id 用户主键
     * @return 用户信息；不存在时返回 null
     */
    UserBO selectById(Long id);

    /**
     * 新增用户记录；null 字段不写入，以便数据库默认值生效。
     *
     * @param userBO 待新增的用户信息
     * @return 回填生成主键后的同一对象
     */
    UserBO insert(UserBO userBO);

    /**
     * 按主键更新用户记录，并刷新更新时间。
     *
     * @param userBO 待更新的用户信息，其 id 定位目标记录
     * @return 更新行数大于 0 时为 true
     */
    boolean update(UserBO userBO);

    /**
     * 删除用户：先逻辑删除其在全部租户下的用户-角色分配，
     * 再逻辑删除用户记录本身（delFlag 置 1）；不带租户条件。
     *
     * @param id 用户主键
     * @return 用户记录被删除时返回 true；用户不存在或已删除时返回 false（角色分配可能已被删除）
     */
    boolean deleteById(Long id);

    /**
     * 跨租户查询用户持有的角色（绕过当前租户过滤）：只计启用（status=1）且未删除
     * （delFlag=0）的角色，未过滤角色分配的状态、删除标记与所属租户，
     * 按角色 id 升序返回，不去重。
     *
     * @param userId 用户主键，必填且须为正数
     * @return 角色列表，含其在各租户下持有的角色；无有效角色时返回空列表
     */
    List<RoleBO> selectRolesByUserId(Long userId);

    /**
     * 按邮箱精确查询用户，不校验账号状态与删除标记，也不带租户条件。
     *
     * @param email 用户邮箱
     * @return 用户信息；不存在时返回 null
     */
    UserBO selectByEmail(String email);

    /**
     * 按用户名查询启用（status=1）且未删除的用户，供登录校验；不含角色信息，
     * 角色需另行查询。
     *
     * @param username 登录用户名
     * @return 活跃用户信息；不存在或已停用、已删除时返回 null
     */
    UserBO selectActiveUserByUsername(String username);

    /**
     * 判断用户是否属于当前租户作用域：用户本身启用且未删除，
     * 且在该租户下有启用且未删除的角色分配。
     *
     * @param userId 待校验的用户主键
     * @param currentTenantId 当前租户
     * @return 两项条件同时满足时为 true；参数无效时为 false
     */
    boolean isUserInScope(Long userId, TenantId currentTenantId);
}
