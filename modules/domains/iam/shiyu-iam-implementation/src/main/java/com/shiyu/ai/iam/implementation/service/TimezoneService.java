package com.shiyu.ai.iam.implementation.service;

import com.shiyu.ai.iam.implementation.request.SetTimezoneRequest;
import com.shiyu.ai.iam.implementation.vo.TimezoneOptionVO;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 时区服务：提供可选时区列表，并读写当前用户保存在 extInfo 中的时区偏好，
 * 未设置时默认 Asia/Shanghai。
 */
public interface TimezoneService {
    /**
     * 根据条件查询并返回所需数据。
     *
     * @return 符合条件的结果集合。
     */
    List<TimezoneOptionVO> getTimezoneOptions();

    /**
     * 读取 actor 本人的时区偏好；用户不存在或未设置时返回默认时区 Asia/Shanghai。
     *
     * @param actor 操作者上下文，取其用户 id，actor 为 null 时抛错
     * @return 时区标识，如 Asia/Shanghai
     */
    String getTimezone(ActorContext actor);

    /**
     * 保存 actor 本人的时区偏好到用户 extInfo，保留 extInfo 中其他已有键。
     * 时区不在可选枚举内或用户不存在时返回 false。
     *
     * @param actor 操作者上下文，取其用户 id，actor 为 null 时抛错
     * @param request 待保存的时区标识，须为可选时区枚举值
     * @return 是否保存成功
     */
    boolean setTimezone(ActorContext actor, SetTimezoneRequest request);
}
