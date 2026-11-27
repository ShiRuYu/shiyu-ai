package com.shiyu.ai.memory.implementation.domain.magma.port;

/**
 * 记忆读取的访问策略：按请求上下文决定一条记忆事件是否可读。
 *
 * <p>调用方（MagmaMemoryService）把请求方身份和事件坐标一起传进来；
 * 策略本身不查库、不感知调用链，只做规则判断。记忆没有共享语义，
 * 默认不跨租户、不跨所有者放行；需要共享时由业务方提供自定义实现覆盖。
 */
public interface MemoryAccessPolicy {
    /**
     * 判断请求方是否可以读取该记忆事件。
     *
     * @param request 本次读取的完整上下文（请求方身份 + 事件坐标）。
     * @return 允许读取返回 true，否则 false。
     */
    boolean canRead(MemoryAccessRequest request);
}
