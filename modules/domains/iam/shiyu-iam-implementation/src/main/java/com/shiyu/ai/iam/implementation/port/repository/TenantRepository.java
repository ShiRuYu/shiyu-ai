package com.shiyu.ai.iam.implementation.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.*;

/**
 * 租户树仓储：分页范围限于当前租户及其后代；单条读取与树遍历跨租户执行，
 * 避免当前租户的自动过滤截断父子关系；删除时级联清理整棵子树的安全数据。
 */
public interface TenantRepository {
    /**
     * 分页查询当前租户及其全部后代中未删除（delFlag=0）的租户，按主键升序。
     *
     * @param tenantId 当前租户，作为可见租户子树的根
     * @param pageNo 页码，从 1 开始；为 null 时按第 1 页
     * @param pageSize 每页条数；为 null 时按 10 条
     * @param name 租户名称模糊匹配条件，非空时才生效
     * @param code 租户编码模糊匹配条件，非空时才生效
     * @param status 租户状态精确匹配条件，非 null 时才生效
     * @return total 为符合条件的总数，items 为当前页租户列表
     */
    PageData<TenantBO> selectPage(
            TenantId tenantId,
            Number pageNo,
            Number pageSize,
            String name,
            String code,
            Integer status);

    /**
     * 跨租户查询全部租户（绕过当前租户过滤），
     * 未过滤状态与删除标记，也无显式排序。
     *
     * @return 全部租户列表；无数据时返回空列表
     */
    List<TenantBO> selectAll();

    /**
     * 跨租户按主键读取租户，绕过当前租户的自动过滤；不校验状态与删除标记。
     *
     * @param id 租户主键
     * @return 租户信息；不存在时返回 null
     */
    TenantBO selectById(Long id);

    /**
     * 全量加载租户后沿 parent_id 向上遍历，查询指定租户所在租户树的根租户
     * （parent_id 为 null 的租户）；遍历不做状态与删除标记过滤。
     *
     * @param tenantId 起始租户标识，必填且须为正数
     * @return 根租户主键；起始租户不存在、父链断裂或成环时返回 null
     */
    Long selectRootTenantId(TenantId tenantId);

    /**
     * 保存租户基础记录并返回生成的标识；安全数据由初始化入口另行创建。
     *
     * @param tenantBO 新租户的基础信息。
     * @param sourceTenantId 当前经授权创建租户的来源租户。
     *
     * @return 包含持久化标识的租户信息。
     */
    TenantBO insert(TenantBO tenantBO, TenantId sourceTenantId);

    /**
     * 为新租户创建管理员角色、管理员账号及从授权来源复制的菜单和权限。
     * 调用方必须已经绑定新租户作用域，并验证来源租户的管理权限。
     *
     * @param tenantBO 已持久化的新租户及初始化配置。
     * @param sourceTenantId 经授权提供菜单和权限模板的来源租户。
     */
    void initializeTenantSecurity(TenantBO tenantBO, TenantId sourceTenantId);

    /**
     * 按主键更新租户记录，字段以传入对象为准。
     *
     * @param tenantBO 待更新的租户信息，其 id 定位目标记录
     * @return 更新行数大于 0 时为 true
     */
    boolean update(TenantBO tenantBO);

    /**
     * 按主键逻辑删除租户记录本身（delFlag 置 1），不级联清理其角色、菜单与关联数据
     * （级联删除见 cascadeDelete），也不校验是否存在子租户。
     *
     * @param id 租户主键
     * @return 删除到一行时返回 true，租户不存在或已删除时返回 false
     */
    boolean deleteById(Long id);

    /**
     * 全局（不分租户）检查租户编码是否已被占用，供新建与编辑时校验编码唯一。
     *
     * @param code 待检查的租户编码
     * @param excludeId 编辑时排除的租户自身主键；为 null 时不排除任何记录
     * @return 存在其他同编码租户时为 true
     */
    boolean existsByCode(String code, Long excludeId);

    /**
     * 在事务内级联删除该租户及其全部后代：逐租户删除角色-菜单、角色-权限码、
     * 租户-菜单、租户-权限码、用户-角色关联以及角色、菜单，再删除租户记录本身；
     * 随后删除因此失去全部有效角色分配的用户，以及不再被任何租户引用的权限码。
     *
     * @param tenantId 待删除租户子树的根租户
     */
    void cascadeDelete(TenantId tenantId);

    /**
     * 跨租户按 parent_id 关系遍历租户树，收集根租户自身及全部后代的主键。
     *
     * @param rootId 租户子树的根租户
     * @return 含根租户自身的后代主键列表，顺序不保证
     */
    List<Long> selectDescendantIds(TenantId rootId);
}
