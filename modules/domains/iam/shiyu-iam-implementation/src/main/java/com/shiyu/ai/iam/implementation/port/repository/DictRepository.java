package com.shiyu.ai.iam.implementation.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.iam.implementation.domain.model.DictBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 字典项仓储：字典按租户隔离，查询强制 tenantId 为正数并等值过滤；
 * create、update 的租户由服务层预先写入 DictBO.tenantId。
 */
public interface DictRepository {
    /**
     * 分页查询该租户未删除（delFlag=0）的字典项，按 dictType、dictSort 升序。
     *
     * @param tenantId 租户标识，必填且须为正数
     * @param pageNo 分页页码，从 1 开始；与 pageSize 任一为 null 时不分页、返回全部
     * @param pageSize 每页返回的数据数量
     * @return total 为未删除字典项总数，items 为当前页列表（无数据时为空列表）
     */
    PageData<DictBO> selectPage(TenantId tenantId, Number pageNo, Number pageSize);

    /**
     * 查询该租户全部未删除（delFlag=0）的字典项，按 dictType、dictSort 升序；
     * 不分页、不过滤状态。
     *
     * @param tenantId 租户标识，必填且须为正数
     * @return 字典项列表；无数据时返回空列表
     */
    List<DictBO> selectAll(TenantId tenantId);

    /**
     * 按主键在该租户内查询字典项；未过滤删除标记，已删除的行也可能返回。
     *
     * @param tenantId 租户标识，必填且须为正数
     * @param id 字典项标识
     * @return 字典项；不存在或不属于该租户时返回 null
     */
    DictBO selectById(TenantId tenantId, Long id);

    /**
     * 查询该租户下指定字典类型的未删除字典项，按 dictSort 升序。
     *
     * @param tenantId 租户标识，必填且须为正数
     * @param dictType 字典类型，精确匹配
     * @return 字典项列表；无匹配时返回空列表
     */
    List<DictBO> selectByDictType(TenantId tenantId, String dictType);

    /**
     * 插入一条字典项（选择性插入，null 字段走数据库默认值）。
     *
     * @param dictBO 待插入的字典项，tenantId 须已由服务层设置
     * @return 入参对象本身，主键已回填到其 id
     */
    DictBO create(DictBO dictBO);

    /**
     * 按 dictBO.id 更新字典项并原样返回入参，不回查数据库，
     * 故返回值不能用来判断该行是否存在；租户范围由服务层固定的 tenantId 与框架过滤保证。
     *
     * @param dictBO 待更新的字典项；为 null 或 id 为 null 时返回 null
     * @return 入参对象本身；入参或其 id 为 null 时返回 null
     */
    DictBO update(DictBO dictBO);

    /**
     * 逻辑删除该租户下指定字典项（delFlag 置 1），以 id 与 tenantId 共同定位，
     * 不属于该租户的行不受影响。
     *
     * @param tenantId 租户标识，必填且须为正数
     * @param id 字典项标识
     */
    void deleteById(TenantId tenantId, Long id);

    /**
     * 逐条逻辑删除该租户下指定字典项（delFlag 置 1），每条均以 id 与 tenantId 共同定位。
     *
     * @param tenantId 租户标识，必填且须为正数
     * @param ids 待删除的字典项标识集合；为 null 时抛 NullPointerException
     */
    void deleteByIds(TenantId tenantId, List<Long> ids);
}
