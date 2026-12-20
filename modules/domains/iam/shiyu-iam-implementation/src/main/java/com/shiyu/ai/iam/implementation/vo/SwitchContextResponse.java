package com.shiyu.ai.iam.implementation.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 切换角色或租户后的上下文返回：刷新后的用户信息与可切换租户列表，前端据此重绘菜单与租户入口。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("serial")
public class SwitchContextResponse implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 切换后的用户信息（含角色、extInfo 等） */
    private UserVO userInfo;

    /** 用户所属租户列表（含子租户） */
    private List<TenantInfoVO> tenants;
}
