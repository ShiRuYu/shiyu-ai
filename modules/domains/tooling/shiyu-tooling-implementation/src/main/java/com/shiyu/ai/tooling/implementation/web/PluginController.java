package com.shiyu.ai.tooling.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.tooling.implementation.plugin.market.model.PluginMarketEntry;
import com.shiyu.ai.tooling.implementation.plugin.market.service.PluginMarketService;
import com.shiyu.ai.tooling.implementation.plugin.registry.PluginRegistry;
import com.shiyu.ai.tooling.implementation.plugin.vo.PluginInfoVO;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import com.shiyu.ai.tooling.contract.plugin.spi.Plugin;
import com.shiyu.ai.tooling.contract.plugin.spi.PluginDescriptor;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 插件管理与市场 HTTP 接口（/api/tooling/plugins）：生命周期操作转交
 * PluginRegistry，市场操作转交 PluginMarketService；各端点以 plugin:* 权限守卫，
 * 生命周期失败统一返回脱敏的「操作失败，请稍后重试」，不外泄异常细节。
 */
@Slf4j
@Tag(name = "插件系统", description = "Plugin System")
@RestController
@RequestMapping("/api/tooling/plugins")
public class PluginController {

    /**
     * 插件注册表门面，安装/启停/卸载与状态查询入口。
     */
    private final PluginRegistry registry;
    /**
     * 插件市场服务，查市场条目与安装来源。
     */
    private final PluginMarketService market;

    /**
     * 注入插件注册表与市场服务。
     *
     * @param pluginRegistry 插件生命周期与目录扫描的入口
     * @param market 插件市场条目的发布、查询与禁用服务
     */
    public PluginController(PluginRegistry pluginRegistry, PluginMarketService market) {
        this.registry = pluginRegistry;
        this.market = market;
    }

    /**
     * 列出全部已安装插件（id、名称、版本、描述、状态与加载时刻）。
     *
     * @return 插件信息列表，无插件时为空列表
     */
    @Operation(summary = "列出所有插件")
    @SaCheckPermission("plugin:list")
    @GetMapping
    public Result<List<PluginInfoVO>> listPlugins() {
        List<PluginInfoVO> plugins =
                registry.listPlugins().stream()
                        .map(
                                d -> {
                                    PluginInfoVO vo = new PluginInfoVO();
                                    vo.setId(d.getId());
                                    vo.setName(d.getName());
                                    vo.setVersion(d.getVersion());
                                    vo.setDescription(d.getDescription());
                                    vo.setState(d.getState().name());
                                    vo.setLoadedAt(String.valueOf(d.getLoadedAt()));
                                    return vo;
                                })
                        .collect(Collectors.toList());
        return Result.success(plugins);
    }

    /**
     * 启动指定插件；in-process 未启用、插件不存在或启动失败时返回脱敏失败结果。
     *
     * @param pluginId 要启动的插件 id
     * @return 成功或脱敏的失败结果
     */
    @Operation(summary = "启动插件")
    @SaCheckPermission("plugin:start")
    @PostMapping("/start")
    public Result<Void> startPlugin(@RequestParam String pluginId) {
        try {
            registry.start(pluginId);
            return Result.success();
        } catch (Exception e) {
            return lifecycleFailure("启动", pluginId, e);
        }
    }

    /**
     * 停止指定插件；未安装时静默成功，in-process 未启用时返回脱敏失败结果。
     *
     * @param pluginId 要停止的插件 id
     * @return 成功或脱敏的失败结果
     */
    @Operation(summary = "停止插件")
    @SaCheckPermission("plugin:stop")
    @PostMapping("/stop")
    public Result<Void> stopPlugin(@RequestParam String pluginId) {
        try {
            registry.stop(pluginId);
            return Result.success();
        } catch (Exception e) {
            return lifecycleFailure("停止", pluginId, e);
        }
    }

    /**
     * 卸载指定插件（停止、销毁并关闭其 ClassLoader）；未安装时静默成功，
     * in-process 未启用时返回脱敏失败结果。
     *
     * @param pluginId 要卸载的插件 id
     * @return 成功或脱敏的失败结果
     */
    @Operation(summary = "卸载插件")
    @SaCheckPermission("plugin:uninstall")
    @PostMapping("/uninstall")
    public Result<Void> uninstallPlugin(@RequestParam String pluginId) {
        try {
            registry.uninstall(pluginId);
            return Result.success();
        } catch (Exception e) {
            return lifecycleFailure("卸载", pluginId, e);
        }
    }

    /**
     * 重新扫描插件目录，加载并自动启动新发现的插件；in-process 未启用时
     * 扫描跳过，仍返回成功。
     *
     * @return 成功或脱敏的失败结果
     */
    @Operation(summary = "重新扫描插件目录")
    @SaCheckPermission("plugin:scan")
    @PostMapping("/scan")
    public Result<Void> rescan() {
        try {
            registry.scanAndLoadPlugins();
            return Result.success();
        } catch (Exception e) {
            return lifecycleFailure("扫描", null, e);
        }
    }

    private Result<Void> lifecycleFailure(String operation, String pluginId, Exception exception) {
        log.error("插件{}失败: pluginId={}", operation, pluginId, exception);
        return Result.fail(operation + "失败，请稍后重试");
    }

    /**
     * 列出插件市场全部条目。
     *
     * @return 市场条目列表
     */
    @SaCheckPermission("plugin:market")
    @GetMapping("/market")
    public Result<List<PluginMarketEntry>> market() {
        return Result.success(market.list());
    }

    /**
     * 向市场发布插件条目：服务端校验清单签名、可信发布者与 checksum，
     * 未签名条目仅在服务端与请求 developmentMode 同为 true 时放行，校验失败抛
     * SecurityException。
     *
     * @param entry 待发布的市场条目（含清单、签名与发布者公钥）
     * @param developmentMode 是否以开发模式发布（默认 false）
     * @return 落库后的条目，含服务端计算的 checksum 与发布时间
     */
    @SaCheckPermission("plugin:market")
    @PostMapping("/market/publish")
    public Result<PluginMarketEntry> publish(
            @RequestBody PluginMarketEntry entry,
            @RequestParam(defaultValue = "false") boolean developmentMode) {
        return Result.success(market.publish(entry, developmentMode));
    }

    /**
     * 禁用市场条目（置为不可用，不卸载已安装的插件实例）。
     *
     * @param pluginId 要禁用的市场条目 id
     * @return 成功结果
     */
    /** 安装市场条目：仅内置来源（builtin:）可直接安装启动，外部 JAR 需走目录扫描与签名校验。 */
    @SaCheckPermission("plugin:market")
    @PostMapping("/market/{pluginId}/install")
    public Result<Void> installFromMarket(@PathVariable String pluginId) {
        try {
            PluginMarketEntry entry = market.find(pluginId);
            if (entry == null || !entry.enabled()) return Result.fail("插件不存在或已下线");
            if (entry.source() == null || !entry.source().startsWith("builtin:"))
                return Result.fail("外部插件需经签名校验后通过插件目录安装");
            String entrypoint = entry.manifest().replaceAll(".*\"entrypoint\"\\s*:\\s*\"([^\"]+)\".*", "$1");
            Plugin plugin = (Plugin) Class.forName(entrypoint).getDeclaredConstructor().newInstance();
            registry.installBuiltin(new PluginDescriptor(entry.id(), plugin.getName(), entry.version(),
                    "内置插件", "shiyu", entrypoint, Map.of()), plugin);
            return Result.success();
        } catch (Exception e) {
            return lifecycleFailure("安装", pluginId, e);
        }
    }

    @SaCheckPermission("plugin:market")
    @PostMapping("/market/{pluginId}/disable")
    public Result<Void> disable(@PathVariable String pluginId) {
        market.disable(pluginId);
        return Result.success();
    }
}
