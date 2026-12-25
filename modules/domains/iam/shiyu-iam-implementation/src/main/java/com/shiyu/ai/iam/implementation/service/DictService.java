package com.shiyu.ai.iam.implementation.service;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.iam.implementation.request.DictRequest;
import com.shiyu.ai.iam.implementation.vo.DictVO;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 字典项服务：actor 当前租户内字典的分页/按类型查询与增删改，不跨租户。
 * 按类型查询走租户隔离的本地缓存（10 分钟过期），写操作失效对应类型的缓存。
 */
public interface DictService {
    /**
     * 分页查询 actor 当前租户的全部字典项。
     *
     * @param actor 操作者上下文，取其当前租户
     * @param pageNo 页码，从 1 开始
     * @param pageSize 每页条数
     * @return total 为总条数，items 为当前页字典项
     */
    PageData<DictVO> pageView(ActorContext actor, Number pageNo, Number pageSize);

    /**
     * 按字典类型查询 actor 当前租户的字典项，优先读本地缓存。
     *
     * @param actor 操作者上下文，取其当前租户并隔离缓存
     * @param dictType 字典类型编码
     * @return 该类型下的字典项列表
     */
    List<DictVO> byTypeView(ActorContext actor, String dictType);

    /**
     * 在 actor 当前租户下新建字典项，落库后失效该类型的查询缓存。
     *
     * @param actor 操作者上下文，新字典项归属其当前租户
     * @param request 字典类型、标签、值、排序、样式类、是否默认、备注与状态
     * @return 落库后的字典项
     */
    DictVO create(ActorContext actor, DictRequest request);

    /**
     * 更新字典项并按请求中的字典类型失效查询缓存；
     * 字典不存在或不属于 actor 当前租户时返回 null。
     *
     * @param actor 操作者上下文，限定可更新的租户范围
     * @param id 待更新字典项 id
     * @param request 更新后的字典类型、标签、值、排序、样式类、是否默认、备注与状态
     * @return 更新后的字典项，不存在或越租户时返回 null
     */
    DictVO update(ActorContext actor, Long id, DictRequest request);

    /**
     * 删除 actor 当前租户内的单个字典项，删除后失效该字典类型的按类型查询缓存；
     * 字典项不存在或不属于当前租户时静默无操作，不抛错。
     *
     * @param actor 操作者上下文，限定可删除的租户范围
     * @param id 待删除字典项 id
     */
    void deleteById(ActorContext actor, Long id);

    /**
     * 逐个删除 actor 当前租户内的字典项（非批量 SQL），每删一个失效其字典类型的
     * 查询缓存；不存在或不属于当前租户的 id 跳过，其余照常删除。
     *
     * @param actor 操作者上下文，限定可删除的租户范围
     * @param ids 待删除字典项 id 列表，不可为 null
     */
    void deleteByIds(ActorContext actor, List<Long> ids);
}
