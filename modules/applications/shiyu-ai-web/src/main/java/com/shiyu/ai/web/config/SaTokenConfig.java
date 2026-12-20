package com.shiyu.ai.web.config;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.filter.SaServletFilter;
import cn.dev33.satoken.router.SaRouter;
import cn.dev33.satoken.stp.StpUtil;
import cn.dev33.satoken.strategy.SaStrategy;
import cn.dev33.satoken.util.SaFoxUtil;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.enums.BizResultCode;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.web.config.WebPublicPathContributor;

import jakarta.annotation.PostConstruct;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Sa-Token Web 配置：把 token 生成策略改为 64 位随机不透明字符串，并装配全局登录过滤器——
 * 除公开路径外所有请求须已登录，未登录返回 401 统一结果体、其他鉴权异常返回 400。
 */
@Configuration
public class SaTokenConfig {

    /**
     * 各模块贡献的免登录公开路径，汇总后作为过滤器排除路径。
     */
    private final List<WebPublicPathContributor> publicPathContributors;

    /**
     * 注入各模块的公开路径贡献者，装配过滤器时汇总为排除清单。
     *
     * @param publicPathContributors 各模块声明的免登录路径贡献者。
     */
    public SaTokenConfig(List<WebPublicPathContributor> publicPathContributors) {
        this.publicPathContributors = publicPathContributors;
    }

    /**
     * 重写 Sa-Token 框架内部算法策略
     *
     * <p>格式：64 位随机不透明字符串（{@code [A-Za-z0-9]{64}}），不含任何用户信息。
     * token 与 userId 的对应关系只存在服务端（登录时写入用户 ext_info 的 tokens
     * 映射，校验时由 {@code SaTokenDaoImpl} 经该映射反查），拿到 token 本身
     * 反推不出 userId，伪造的 token 也查不到对应关系、通不过校验。
     *
     * <p>旧格式 {@code Base64(userId)_{random50}} 是可逆的：前缀解码即 userId，
     * 任何人都能从 token 里读出用户 id 并拼出“合法形态”的 token。该格式已不再
     * 被接受：{@code SaTokenDaoImpl} 不再从 token 前缀解析 userId，已签发的旧
     * token 在部署后立即失效，持有旧 token 的用户需重新登录。
     */
    @PostConstruct
    public void rewriteSaStrategy() {
        SaStrategy.instance.createToken =
                (loginId, loginType) -> SaFoxUtil.getRandomString(64);
    }

    /**
     * Sa-Token 全局过滤器（Servlet 版） 替代 SaInterceptor 的路由拦截方式，对异步派发更友好
     *
     * <p>排除路径由 {@link WebPublicPathPatterns} 统一汇总，Servlet 过滤器与 MVC 拦截器共享同一份配置。
     */
    @Bean
    public SaServletFilter saServletFilter() {
        SaServletFilter filter =
                new SaServletFilter()
                .addInclude("/**")
                .addExclude(
                        WebPublicPathPatterns.all(publicPathContributors)
                                .toArray(String[]::new));
        return filter
                .setAuth(
                        obj -> {
                            // 鉴权：检查是否登录
                            SaRouter.match("/**").check(r -> StpUtil.checkLogin());
                        })
                .setError(
                        e -> {
                            BizResultCode resultCode = BizResultCode.BAD_REQUEST;
                            if (e instanceof NotLoginException) {
                                resultCode = BizResultCode.UNAUTHORIZED;
                            }
                            return JSONUtils.toJsonString(Result.fail(resultCode));
                        });
    }
}
