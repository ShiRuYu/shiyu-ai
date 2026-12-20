package com.shiyu.ai.iam.implementation.port.repository;

import com.shiyu.ai.iam.implementation.domain.model.UserBO;

/**
 * Sa-Token 会话持久化仓储：令牌与会话数据存放在用户记录的 extInfo 中，
 * 本接口按用户主键或令牌值定位记录，不做租户过滤。
 */
public interface SaTokenUserRepository {
    /**
     * 按主键读取用户记录，供 Sa-Token 恢复会话时取 extInfo；不校验租户与账号状态。
     *
     * @param userId 用户主键
     * @return 用户信息；不存在时返回 null
     */
    UserBO selectById(Long userId);

    /**
     * 内存中的反向索引丢失后，查询已持久化随机令牌的所属用户。
     *
     * @param tokenValue 不含 Sa-Token 键前缀的不透明令牌值
     * @return 持有该令牌的用户标识；未找到时返回 null
     */
    Long findUserIdByToken(String tokenValue);

    /**
     * 仅在用户扩展信息仍等于预期旧值时写入新值，避免并发更新相互覆盖。
     *
     * @param user 携带用户标识及新扩展信息的对象
     * @param expectedExtInfo 更新前应匹配的扩展信息
     * @return 条件更新成功时为 true，旧值已变化或用户不存在时为 false
     */
    boolean updateExtInfo(UserBO user, String expectedExtInfo);

    /** 原子移除一个有效令牌及其会话，并返回所属用户。 */
    Long consumeToken(String tokenValue);

}
