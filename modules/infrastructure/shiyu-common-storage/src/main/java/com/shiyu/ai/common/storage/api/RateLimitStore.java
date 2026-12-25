package com.shiyu.ai.common.storage.api;

import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import java.time.Duration;

/**
 * 限流计数存储：固定窗许可累计（{@link #consume}）与滑动窗尝试计数加封禁
 * （{@link #consumeSlidingWindow}）两种语义共用同一底座，本地实现仅单实例
 * 计数、Redis 实现跨实例共享。两种语义的计数空间相互独立，同 key 不串扰。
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

    /**
     * 滑动窗口尝试计数：先剔除窗口外的历史尝试，再把本次尝试计入；
     * 窗口内累计不超过 {@code limit} 放行，超过则拒绝并封禁
     * {@code lockDuration}（封禁由调用方算好含抖动的时长传入）。
     * 封禁期内直接拒绝且不计数、不延长封禁；触发封禁的那次尝试本身
     * 已计入窗口，封禁到期后窗口内未过期的尝试仍参与计数。
     * 供登录限流一类"尝试即计数、超限封禁"语义使用，与固定窗
     * {@link #consume} 的"超限不累计"语义不同，不可互换。
     *
     * @param key 限流维度键，如客户端 IP
     * @param limit 窗口内允许的最大尝试次数
     * @param window 滑动窗口时长
     * @param lockDuration 超限后的封禁时长
     * @return 放行/拒绝判定与封禁剩余毫秒；参数非法（key 空、
     *     limit 非正、window/lockDuration 非正）返回拒绝且不计数、不封禁
     */
    Decision consumeSlidingWindow(String key, long limit, Duration window, Duration lockDuration);

    /**
     * 清除该 key 的滑动窗尝试记录与封禁状态，之后按全新 key 计数
     * （如登录成功后重置）。key 空时为空操作；不影响固定窗计数。
     *
     * @param key 限流维度键
     */
    void reset(String key);

    /**
     * 滑动窗判定结果。
     *
     * @param allowed 本次尝试是否放行
     * @param locked 是否处于封禁（本次触发或此前已封禁）；参数非法拒绝时为 false
     * @param lockRemainingMillis 封禁剩余毫秒，未封禁时为 0
     */
    record Decision(boolean allowed, boolean locked, long lockRemainingMillis) {

        /** 放行判定。 */
        public static Decision allowedDecision() {
            return new Decision(true, false, 0L);
        }

        /** 封禁拒绝判定。 */
        public static Decision lockedDecision(long lockRemainingMillis) {
            return new Decision(false, true, Math.max(0L, lockRemainingMillis));
        }

        /** 参数非法拒绝判定（不计数、不封禁）。 */
        public static Decision rejectedDecision() {
            return new Decision(false, false, 0L);
        }
    }
}
