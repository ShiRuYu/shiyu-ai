package com.shiyu.ai.iam.implementation.service;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.iam.implementation.request.TenantRequest;
import com.shiyu.ai.iam.implementation.vo.TenantVO;
import com.shiyu.ai.kernel.context.ActorContext;

/**
 * 租户服务：租户查询与增删改。可见范围为：无主租户的平台管理员可见全部租户，
 * 其余 actor 只可见当前租户及其后代租户；新建子租户时初始化其安全配置与模块默认配置。
 */
public interface TenantService {
    /**
     * 列出 actor 可见范围内的全部租户（平铺列表，非树形）。
     *
     * @param actor 操作者上下文，决定可见的租户范围
     * @return 可见租户列表
     */
    java.util.List<TenantVO> allTenantsView(ActorContext actor);

    /**
     * 查询单个租户详情；id 不合法或租户不在 actor 可见范围内时返回 null。
     *
     * @param actor 操作者上下文，决定可见的租户范围
     * @param id 目标租户 id
     * @return 租户详情，不可见或不存在时返回 null
     */
    TenantVO detailView(ActorContext actor, Long id);

    /**
     * 创建并保存业务对象。
     *
     * @param actor 当前操作主体上下文。
     * @param request 请求参数。
     *
     * @return 条件是否满足。
     */
    boolean createTenant(ActorContext actor, TenantRequest request);

    /**
     * 更新业务对象及其关联数据。
     *
     * @param actor 当前操作主体上下文。
     * @param id 目标对象标识。
     * @param request 请求参数。
     *
     * @return 条件是否满足。
     */
    boolean updateTenant(ActorContext actor, Long id, TenantRequest request);

    /**
     * 以 actor 当前租户为范围根分页查询租户，可按名称、编码、状态筛选。
     *
     * @param actor 操作者上下文，取其当前租户作为查询范围根
     * @param pageNo 页码，从 1 开始
     * @param pageSize 每页条数
     * @param name 租户名称筛选条件，空表示不按名称过滤
     * @param code 租户编码筛选条件，空表示不按编码过滤
     * @param status 租户状态筛选条件，null 表示不按状态过滤
     * @return 当前页租户与筛选后总数
     */
    PageData<TenantVO> getTenantPage(
            ActorContext actor,
            Number pageNo,
            Number pageSize,
            String name,
            String code,
            Integer status);

    /**
     * 删除指定业务对象或关联数据。
     *
     * @param actor 当前操作主体上下文。
     * @param id 目标对象标识。
     *
     * @return 条件是否满足。
     */
    boolean deleteTenant(ActorContext actor, Long id);
}
