package com.shiyu.ai.conversation.implementation.web.controller;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.conversation.implementation.domain.port.ChatProductRepository;
import com.shiyu.ai.kernel.context.TenantId;


/**
 * 为拆分后的聊天产品资源控制器提供共享仓储和当前调用者标识，不承载端点或资源业务规则。
 */
abstract class ChatProductControllerSupport {
    /** 聊天产品资产仓储，由各资源控制器按自身资源类型调用。 */
    protected final ChatProductRepository repository;

    /**
     * 保存共享的聊天产品资产仓储。
     */
    protected ChatProductControllerSupport(ChatProductRepository repository) {
        this.repository = repository;
    }

    /**
     * 生成新资产使用的随机标识。
     */
    protected String id() {
        return Ids.hyphenated();
    }

    /**
     * 返回当前请求所属租户的类型化标识。
     */
    protected TenantId tenantId() {
        return new TenantId(ActorContextHttpAdapter.tenantId());
    }

    /**
     * 返回当前请求所属租户的数值标识。
     */
    protected long tenant() {
        return tenantId().value();
    }

    /**
     * 返回当前请求用户的数值标识。
     */
    protected long user() {
        return ActorContextHttpAdapter.userId();
    }
}
