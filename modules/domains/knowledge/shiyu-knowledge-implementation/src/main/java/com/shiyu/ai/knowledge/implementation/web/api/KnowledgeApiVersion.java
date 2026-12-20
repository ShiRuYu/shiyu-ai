package com.shiyu.ai.knowledge.implementation.web.api;

import com.shiyu.ai.common.foundation.exception.ServiceException;

/**
 * 知识域 HTTP 接口版本约定：version 请求头缺省为 1，显式传入时仅接受 1 或 v1。
 */
public final class KnowledgeApiVersion {

    /**
     * 携带接口版本的请求头名称。
     */
    public static final String HEADER = "version";
    /**
     * 当前支持的接口版本。
     */
    public static final String CURRENT = "1";

    private KnowledgeApiVersion() {}

    /**
     * 校验 version 请求头：为空或为 1/v1 时放行，其余抛 ServiceException 拒绝。
     *
     * @param version 请求头传入的接口版本，可为空
     */
    public static void requireCurrent(String version) {
        if (version == null || version.isBlank()) {
            return;
        }
        if (!CURRENT.equals(version) && !("v" + CURRENT).equalsIgnoreCase(version)) {
            throw new ServiceException("不支持的知识库接口版本: " + version);
        }
    }
}
