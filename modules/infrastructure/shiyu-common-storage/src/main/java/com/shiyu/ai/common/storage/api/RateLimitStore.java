package com.shiyu.ai.common.storage.api;

import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import java.time.Duration;

/**
 * 限流计数存储：在固定时间窗内按 key 累计消耗的许可数，超过上限拒绝，窗口过期后重新计数。
 */
public interface RateLimitStore {
    /**
     * 尝试在当前窗口内消耗 permits 个许可，累计不超过 limit 才放行。
     *
     * @param key 限流维度键，如租户或接口标识
     *
     * @param permits 本次请求消耗的许可数
     * @param limit 窗口内许可上限
     *
     * @param window 计数窗口时长，首个放行请求起算
     * @return 未超限返回 true 并累计本次 permits；超限返回 false 且不累计（也不开启新窗口），
     *     被拒请求不占用后续额度。参数非法（key 空、permits/limit 非正、window 非正）返回 false 且不累计
     */
    boolean consume(String key, long permits, long limit, Duration window);
}
