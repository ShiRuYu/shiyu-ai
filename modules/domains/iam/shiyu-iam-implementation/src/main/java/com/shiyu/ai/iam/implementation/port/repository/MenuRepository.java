package com.shiyu.ai.iam.implementation.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.iam.implementation.domain.model.MenuBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 菜单仓储：菜单按租户隔离，查询以 menu.tenantId 等值过滤且 tenantId 必填；
 * insert 时同步建立租户-菜单关联，角色可见菜单经角色-菜单关联解析。
 */
public interface MenuRepository {
    /**
     * 查询该租户全部菜单（以 menu.tenantId 等值过滤），
     * 未过滤状态与删除标记，也无显式排序。
     *
     * @param tenantId 租户标识，必填
     * @return 菜单列表；无数据时返回空列表
     */
    List<MenuBO> selectAll(TenantId tenantId);

    /**
     * 查询该租户下指定类型的全部菜单，type 精确匹配；
     * 未过滤状态与删除标记，也无显式排序。
     *
     * @param tenantId 租户标识，必填
     * @param type 菜单类型（如 CATALOG、MENU、BUTTON），精确匹配
     * @return 菜单列表；无匹配时返回空列表
     */
    List<MenuBO> selectAllByType(TenantId tenantId, String type);

    /**
     * 查询该租户下排除指定类型后的全部菜单；
     * 未过滤状态与删除标记，也无显式排序。
     *
     * @param tenantId 租户标识，必填
     * @param type 要排除的菜单类型（如 BUTTON），按不等于过滤
     * @return 菜单列表；无匹配时返回空列表
     */
    List<MenuBO> selectAllExcludingType(TenantId tenantId, String type);

    /**
     * 按主键在该租户内查询未删除（delFlag=0）的菜单。
     *
     * @param tenantId 租户标识，必填
     * @param id 菜单标识
     * @return 菜单；不存在、不属于该租户或已删除时返回 null
     */
    MenuBO selectById(TenantId tenantId, Long id);

    /**
     * 插入菜单（选择性插入）；menuBO.tenantId 非空时另插入一条 status=1 的租户-菜单关联。
     *
     * @param menuBO 待插入的菜单
     * @return 入参对象本身，主键已回填到其 id
     */
    MenuBO insert(MenuBO menuBO);

    /**
     * 按 menuBO.id 更新菜单一行，未显式加租户条件。
     *
     * @param menuBO 待更新的菜单，id 必填
     * @return 更新到一行时返回 true，菜单不存在时返回 false
     */
    boolean update(MenuBO menuBO);

    /**
     * 删除该租户下指定菜单及其全部后代子菜单（仅未删除 delFlag=0 的节点参与子树收集）：
     * 先删除这些菜单的角色-菜单关联（逻辑删除）与租户-菜单关联（物理删除），
     * 再逻辑删除菜单行（delFlag 置 1）。
     *
     * @param tenantId 租户标识，必填
     * @param id 菜单标识
     * @return 找到该菜单并执行删除时返回 true；菜单不存在、不属于该租户或已删除时返回 false
     */
    boolean deleteById(TenantId tenantId, Long id);

    /**
     * 分页查询该租户未删除的菜单，按 order、id 升序。
     *
     * @param tenantId 租户标识，必填
     * @param pageNo 分页页码，从 1 开始；为 null 时按 1 处理
     * @param pageSize 每页返回的数据数量；为 null 时按 10 处理
     * @param name 菜单名称模糊匹配；为 null 或空白时不加此条件
     * @param code 菜单编码模糊匹配；为 null 或空白时不加此条件
     * @param type 菜单类型，转大写后精确匹配；为 null 或空白时不加此条件
     * @param status 菜单状态，精确匹配；为 null 时不加此条件
     * @return total 为符合条件的总数，items 为当前页列表（无数据时为空列表）
     */
    PageData<MenuBO> selectPage(
            TenantId tenantId,
            Number pageNo,
            Number pageSize,
            String name,
            String code,
            String type,
            Integer status);

    /**
     * 查询用户在该租户下可见的启用且未删除菜单，按 order、id 升序。
     * parentSuperAdminSwitch 为 true 时忽略 userId，直接取 roleCode 角色在该租户下被授予的菜单（不去重）；
     * 为 false 时取用户在该租户的角色分配所授予的菜单并去重，roleCode 非空时再限定为该角色。
     *
     * @param tenantId 租户标识，必填，为 null 时抛 IllegalArgumentException
     * @param userId 用户标识，仅 parentSuperAdminSwitch 为 false 时使用
     * @param roleCode 当前角色编码；为 null 时不限定角色（切换分支下则匹配不到角色）
     * @param parentSuperAdminSwitch 是否按父租户超管委派方式、仅凭角色编码取菜单
     * @param excludeType 要排除的菜单类型；为 null 时不排除
     * @return 菜单列表；无可见菜单时返回空列表
     */
    List<MenuBO> selectMenusByUserId(
            TenantId tenantId,
            Long userId,
            String roleCode,
            boolean parentSuperAdminSwitch,
            String excludeType);

    /**
     * 在该租户内按名称精确查重，未过滤状态与删除标记。
     *
     * @param tenantId 租户标识，必填
     * @param name 菜单名称
     * @param excludeId 排除自身的主键，更新查重时传入；为 null 时不排除
     * @return 存在同名菜单时返回 true
     */
    boolean existsByName(TenantId tenantId, String name, Long excludeId);

    /**
     * 在该租户内按路径精确查重，未过滤状态与删除标记。
     *
     * @param tenantId 租户标识，必填
     * @param path 菜单路径
     * @param excludeId 排除自身的主键，更新查重时传入；为 null 时不排除
     * @return 存在相同路径的菜单时返回 true
     */
    boolean existsByPath(TenantId tenantId, String path, Long excludeId);

    /**
     * 查询该租户下指定父菜单的启用且未删除子菜单，按 order、id 升序。
     *
     * @param tenantId 租户标识，必填
     * @param parentId 父菜单标识
     * @return 子菜单列表；无子菜单时返回空列表
     */
    List<MenuBO> selectByParentId(TenantId tenantId, Long parentId);

    /**
     * 查询该租户下指定父菜单、指定类型的子菜单；未过滤状态与删除标记，也无显式排序。
     *
     * @param tenantId 租户标识，必填
     * @param parentId 父菜单标识
     * @param type 菜单类型，精确匹配
     * @return 子菜单列表；无匹配时返回空列表
     */
    List<MenuBO> selectByParentIdAndType(TenantId tenantId, Long parentId, String type);
}
