package com.shiyu.ai.iam.implementation.service.impl;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.iam.implementation.domain.enums.TimezoneEnum;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.port.repository.UserRepository;
import com.shiyu.ai.iam.implementation.request.SetTimezoneRequest;
import com.shiyu.ai.iam.implementation.service.TimezoneService;
import com.shiyu.ai.iam.implementation.vo.TimezoneOptionVO;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 用户时区偏好服务：可选时区来自 {@link TimezoneEnum}，个人选择存放在用户 extInfo JSON 的 {@code timezone}
 * 字段，未设置时默认上海时区。
 */
@Slf4j
@Service
public class TimezoneServiceImpl implements TimezoneService {
    /**
     * 用户仓储，表示当前对象中的对应属性。
     */
    private final UserRepository userRepository;

    /**
     * 注入用户仓储，用于读写用户 extInfo 中的时区偏好。
     *
     * @param userRepository 用户账号仓储
     */
    public TimezoneServiceImpl(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * 列出全部可选时区，将 {@link TimezoneEnum} 逐项转为展示标签与取值。
     *
     * @return 时区选项列表（label 为展示名，value 为时区标识）
     */
    @Override
    public List<TimezoneOptionVO> getTimezoneOptions() {
        return Arrays.stream(TimezoneEnum.values())
                .map(
                        timezone ->
                                TimezoneOptionVO.builder()
                                        .label(timezone.getLabel())
                                        .value(timezone.getValue())
                                        .build())
                .toList();
    }

    /**
     * 读取当前用户的时区偏好（extInfo 的 {@code timezone} 字段）。
     *
     * @param actor 当前操作者上下文，以其用户 ID 定位账号；为空时抛 {@link IllegalArgumentException}
     * @return 已设置的时区标识；用户不存在、extInfo 为空或未设置时返回默认上海时区
     */
    @Override
    public String getTimezone(ActorContext actor) {
        if (actor == null) {
            throw new IllegalArgumentException("actor context is required");
        }
        Long userId = actor.userId().value();
        String current = TimezoneEnum.ASIA_SHANGHAI.getValue();
        UserBO user = userRepository.selectById(userId);
        if (user == null || user.getExtInfo() == null) {
            return current;
        }
        Map<String, Object> extInfo;
        try {
            extInfo = JSONUtils.parseMap(user.getExtInfo());
        } catch (RuntimeException e) {
            // 只读偏好：extInfo 损坏时回退默认时区并留痕，不阻断页面。
            log.warn(
                    "用户 extInfo 解析失败，时区回退默认值: userId={}, extInfoLength={},"
                            + " errorType={}, errorMessage={}",
                    userId,
                    user.getExtInfo().length(),
                    e.getClass().getSimpleName(),
                    e.getMessage());
            return current;
        }
        Object configured = extInfo == null ? null : extInfo.get("timezone");
        return configured == null ? current : String.valueOf(configured);
    }

    /**
     * 设置当前用户的时区偏好：先校验时区在 {@link TimezoneEnum} 内，再合并写入 extInfo（保留其中其他字段）并更新用户。
     *
     * @param actor 当前操作者上下文，以其用户 ID 定位账号；为空时抛 {@link IllegalArgumentException}
     * @param request 待设置的时区标识
     * @return 更新成功返回 {@code true}；请求为空、时区不合法或用户不存在时返回 {@code false}
     */
    @Override
    public boolean setTimezone(ActorContext actor, SetTimezoneRequest request) {
        if (request == null || !TimezoneEnum.isValid(request.getTimezone())) {
            return false;
        }
        if (actor == null) {
            throw new IllegalArgumentException("actor context is required");
        }
        Long userId = actor.userId().value();
        UserBO user = userRepository.selectById(userId);
        if (user == null) {
            return false;
        }
        Map<String, Object> extInfo = new HashMap<>();
        if (user.getExtInfo() != null) {
            Map<String, Object> existing;
            try {
                existing = JSONUtils.parseMap(user.getExtInfo());
            } catch (RuntimeException e) {
                // 写路径不能把损坏的 extInfo 当空映射覆盖（会抹掉 tokens/sessions），留痕后抛出。
                log.warn(
                        "用户 extInfo 解析失败，拒绝覆盖写入时区: userId={}, extInfoLength={},"
                                + " errorType={}, errorMessage={}",
                        userId,
                        user.getExtInfo().length(),
                        e.getClass().getSimpleName(),
                        e.getMessage());
                throw e;
            }
            if (existing != null) {
                extInfo.putAll(existing);
            }
        }
        extInfo.put("timezone", request.getTimezone());
        user.setExtInfo(JSONUtils.toJsonString(extInfo));
        return userRepository.update(user);
    }
}
