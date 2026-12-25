package com.shiyu.ai.agent.implementation.service.impl;

import com.shiyu.ai.agent.implementation.domain.model.IntentDefBO;
import com.shiyu.ai.agent.implementation.node.intent.IntentDefinitionFactory;
import com.shiyu.ai.agent.implementation.port.repository.IntentDefRepository;
import com.shiyu.ai.agent.implementation.request.IntentDefRequest;
import com.shiyu.ai.agent.implementation.service.IntentDefService;
import com.shiyu.ai.agent.implementation.vo.IntentDefVO;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.kernel.context.ActorContext;

import jakarta.annotation.Resource;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.List;

/**
 * IntentDefService 实现：意图定义经仓储按租户读写，创建、修改、删除后以 default Agent
 * 的启用定义重载意图定义工厂缓存；刷新失败只记错误日志，不回滚已落库的变更。
 */
@Slf4j
@Service
public class IntentDefServiceImpl implements IntentDefService {
    /**
     * 分页列出意图定义并转 VO；actor 的租户或用户缺失时先抛错。
     *
     * @param actor 调用方上下文，取其租户限定查询范围
     * @param n 页码，从 1 开始；与 s 任一为空时不分页
     * @param s 每页条数
     * @param a 所属 Agent 标识精确筛选，为空时不限
     * @param name 意图名称模糊筛选，为空时不限
     * @param code 意图编码模糊筛选，为空时不限
     * @param cat 意图分类精确筛选，为空时不限
     * @return total 为符合条件的总数，items 为当前页意图定义，按优先级升序
     */
    @Override
    public PageData<IntentDefVO> pageView(
            ActorContext actor,
            Number n,
            Number s,
            String a,
            String name,
            String code,
            String cat) {
        requireActor(actor);
        var p = getPageBO(actor, n, s, a, name, code, cat);
        return new PageData<>(
                MapstructUtils.convert(p.getItems(), IntentDefVO.class), p.getTotal());
    }

    /**
     * 按主键读取意图定义并转 VO；actor 的租户或用户缺失时先抛错。
     *
     * @param actor 调用方上下文，取其租户限定查询范围
     * @param id 意图定义主键
     * @return 意图定义；不存在时为 null
     */
    @Override
    public IntentDefVO detailView(ActorContext actor, Long id) {
        requireActor(actor);
        return MapstructUtils.convert(getByIdBO(actor, id), IntentDefVO.class);
    }

    /**
     * 把请求转 BO 落库新建，随后刷新意图定义工厂缓存，再转 VO 返回。
     *
     * @param actor 调用方上下文，取其租户作为定义的归属
     * @param r 所属 Agent、编码、名称、描述、分类、优先级、置信阈值、目标节点与状态
     * @return 落库后的意图定义
     */
    @Override
    public IntentDefVO create(ActorContext actor, IntentDefRequest r) {
        requireActor(actor);
        return MapstructUtils.convert(
                createBO(actor, MapstructUtils.convert(r, IntentDefBO.class)), IntentDefVO.class);
    }

    /**
     * 把请求转 BO 并以路径 id 为准覆盖更新，随后刷新意图定义工厂缓存，再转 VO 返回。
     *
     * @param actor 调用方上下文，取其租户限定修改范围
     * @param id 意图定义主键
     * @param r 更新后的意图字段
     * @return 更新后的意图定义
     */
    @Override
    public IntentDefVO update(ActorContext actor, Long id, IntentDefRequest r) {
        requireActor(actor);
        IntentDefBO b = MapstructUtils.convert(r, IntentDefBO.class);
        b.setId(id);
        return MapstructUtils.convert(updateBO(actor, b), IntentDefVO.class);
    }

    @Resource private IntentDefRepository intentDefRepository;

    private PageData<IntentDefBO> getPageBO(
            ActorContext actor,
            Number pageNo,
            Number pageSize,
            String agentId,
            String name,
            String code,
            String category) {
        return intentDefRepository.selectPage(
                actor.tenantId(),
                PageQuery.normalizePageNumOrNull(pageNo),
                PageQuery.normalizePageSizeOrNull(pageSize),
                agentId,
                name,
                code,
                category);
    }

    private IntentDefBO getByIdBO(ActorContext actor, Long id) {
        return intentDefRepository.selectById(actor.tenantId(), id);
    }

    private IntentDefBO createBO(ActorContext actor, IntentDefBO bo) {
        IntentDefBO result = intentDefRepository.create(actor.tenantId(), bo);
        refreshFactory(actor);
        return result;
    }

    private IntentDefBO updateBO(ActorContext actor, IntentDefBO bo) {
        IntentDefBO result = intentDefRepository.update(actor.tenantId(), bo);
        refreshFactory(actor);
        return result;
    }

    /**
     * 删除单条意图定义；删除前查得该记录时才刷新意图定义工厂缓存，不存在则只删不刷新。
     *
     * @param actor 调用方上下文，取其租户限定删除范围
     * @param id 意图定义主键
     */
    @Override
    public void deleteById(ActorContext actor, Long id) {
        requireActor(actor);
        IntentDefBO bo = intentDefRepository.selectById(actor.tenantId(), id);
        intentDefRepository.deleteById(actor.tenantId(), id);
        if (bo != null) {
            refreshFactory(actor);
        }
    }

    /**
     * 逐条删除列表中的意图定义，全部删完后无条件刷新一次意图定义工厂缓存。
     *
     * @param actor 调用方上下文，取其租户限定删除范围
     * @param ids 待删除的意图定义主键列表
     */
    @Override
    public void deleteByIds(ActorContext actor, List<Long> ids) {
        requireActor(actor);
        for (Long id : ids) {
            intentDefRepository.deleteById(actor.tenantId(), id);
        }
        refreshFactory(actor);
    }

    /**
     * 列出当前租户意图定义的下拉选项（主键与名称）。
     *
     * @param actor 调用方上下文，取其租户限定查询范围
     * @return 意图定义选项列表
     */
    @Override
    public List<IdNameOptionVO> listAllOptions(ActorContext actor) {
        requireActor(actor);
        return intentDefRepository.selectAllOptions(actor.tenantId());
    }

    private void refreshFactory(ActorContext actor) {
        try {
            List<IntentDefBO> all =
                    intentDefRepository.selectByAgentId(actor.tenantId(), "default");
            IntentDefinitionFactory.reloadFromDb(all);
            log.info("IntentDefinitionFactory 已刷新，共计 {} 条意图定义", all != null ? all.size() : 0);
        } catch (Exception e) {
            log.error("刷新 IntentDefinitionFactory 失败", e);
        }
    }

    private void requireActor(ActorContext actor) {
        if (actor == null || actor.tenantId() == null || actor.userId() == null) {
            throw new ServiceException("当前租户或用户上下文不存在");
        }
    }
}
