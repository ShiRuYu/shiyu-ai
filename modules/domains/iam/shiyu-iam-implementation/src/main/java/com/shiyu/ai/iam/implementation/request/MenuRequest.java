package com.shiyu.ai.iam.implementation.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.shiyu.ai.iam.implementation.domain.model.MenuBO;

import io.github.linpeilie.annotations.AutoMapper;
import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 菜单创建/更新请求：{@code type} 区分目录、路由菜单、外链与内嵌页，
 * {@code parentId} 为空表示根节点；路径、组件、布局与缓存等字段供前端动态路由生成。
 */
@Data
@AutoMapper(target = MenuBO.class, reverseConvertGenerate = false)
@Schema(description = "菜单创建/更新请求")
public class MenuRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 菜单名称，前端菜单与面包屑展示文本。
     */
    @NotBlank(message = "菜单名称不能为空")
    @Schema(description = "菜单名称")
    private String name;

    /**
     * 菜单编码，租户内唯一标识。
     */
    @Schema(description = "菜单编码（唯一标识）")
    private String code;

    /**
     * 菜单类型：CATALOG 目录、MENU 路由菜单、LINK 外链、EMBEDDED 内嵌页。
     */
    @NotBlank(message = "菜单类型不能为空")
    @Schema(description = "菜单类型：CATALOG（目录）/ MENU（路由菜单）/ LINK（外链）/ EMBEDDED（内嵌）")
    private String type;

    /**
     * 父菜单 ID，为空表示根节点；JSON 字段名为 {@code pid}。
     */
    @JsonProperty("pid")
    @Schema(description = "父菜单ID（null表示为根节点）")
    private Long parentId;

    /**
     * 前端路由路径，外链时为跳转地址。
     */
    @Schema(description = "路由路径")
    private String path;

    /**
     * 路由重定向地址，可为空。
     */
    @Schema(description = "重定向地址")
    private String redirect;

    /**
     * 菜单图标标识。
     */
    @Schema(description = "菜单图标")
    private String icon;

    /**
     * 前端组件路径，路由菜单据此加载页面。
     */
    @Schema(description = "组件路径")
    private String component;

    /**
     * 页面布局标识，可为空表示默认布局。
     */
    @Schema(description = "布局")
    private String layout;

    /**
     * 是否缓存页面组件状态（KeepAlive）。
     */
    @Schema(description = "是否缓存")
    private Boolean keepAlive;

    /**
     * 关联的请求方法，用于接口型菜单的权限匹配，可为空。
     */
    @Schema(description = "请求方法")
    private String method;

    /**
     * 菜单描述。
     */
    @Schema(description = "菜单描述")
    private String description;

    /**
     * 是否在菜单中显示，隐藏菜单仍可通过路由访问。
     */
    @Schema(description = "是否显示")
    private Boolean show;

    /**
     * 状态："1" 正常，"0" 停用。
     */
    @Schema(description = "状态（0停用 1正常）")
    private String status;

    /**
     * 同级排序号，越小越靠前。
     */
    @Schema(description = "排序号")
    private Integer order;
}
