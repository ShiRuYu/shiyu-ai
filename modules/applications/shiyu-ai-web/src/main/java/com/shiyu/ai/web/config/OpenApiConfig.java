package com.shiyu.ai.web.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.ExternalDocumentation;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.context.annotation.Bean;

/**
 * 在 SpringDoc 自身配置之前装配 OpenAPI 元信息（标题、版本、许可与外部文档链接），
 * 并声明与 Sa-Token 鉴权对应的安全方案，使 Swagger UI 可填入令牌调试受保护接口；
 * 方案只是文档声明，鉴权仍走 Sa-Token 过滤器，公开接口（如登录）不因此被拦截。
 */
@AutoConfigureBefore(SpringDocConfiguration.class)
@AutoConfiguration
public class OpenApiConfig {

    /**
     * 令牌请求头名，与 Sa-Token 配置 {@code sa-token.token-name} 一致（见 bootstrap 的
     * application.yml），同时用作安全方案名；改配置中的 token-name 时须同步此处。
     */
    private static final String TOKEN_HEADER = "Authorization";

    /**
     * 构建 OpenAPI 文档元信息：标题「时雨AI」、版本 0.1、Apache 2.0 许可与 SpringDoc 外部文档链接，
     * 并把 {@link #TOKEN_HEADER} 头声明为 apiKey 安全方案且设为全局安全要求——后端以
     * {@code sa-token.token-prefix: Bearer} 校验，故填入值须为「Bearer &lt;令牌&gt;」。
     *
     * @return 供 SpringDoc 渲染的 OpenAPI 对象。
     */
    @Bean
    public OpenAPI openApi() {
        return new OpenAPI()
                .info(
                        new Info()
                                .title("时雨AI")
                                .description("接口文档")
                                .contact(new Contact().name("作者").email("邮箱").url("博客地址或不填"))
                                // 参考 Apache 2.0 许可及地址，你可以不配此项
                                .license(
                                        new License()
                                                .name("Apache 2.0")
                                                .url(
                                                        "https://www.apache.org/licenses/LICENSE-2.0.html"))
                                .version("0.1"))
                .components(
                        new Components()
                                .addSecuritySchemes(
                                        TOKEN_HEADER,
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.APIKEY)
                                                .in(SecurityScheme.In.HEADER)
                                                .name(TOKEN_HEADER)
                                                .description(
                                                        "Sa-Token 登录令牌，填入格式：Bearer <令牌>")))
                .addSecurityItem(new SecurityRequirement().addList(TOKEN_HEADER))
                // 引入外部的文档
                .externalDocs(
                        new ExternalDocumentation()
                                .description("SpringDoc Full Documentation")
                                .url("https://springdoc.org/"));
    }

    /**
     * 手动声明 agent 分组：组名 agent 与数据源别名（mybatis-flex datasource agent）冲突，
     * 在 application.yml 的 group-configs 中声明时分组不生效、访问 /v3/api-docs/agent
     * 报 OpenApiResourceNotFoundException，故改在此以 Bean 形式声明；其余分组仍在 yml。
     *
     * @return agent 分组的 GroupedOpenApi。
     */
    @Bean
    public GroupedOpenApi agentGroupedOpenApi() {
        return GroupedOpenApi.builder()
                .group("agent")
                .pathsToMatch("/**")
                .packagesToScan("com.shiyu.ai.agent.implementation.web")
                .build();
    }
}
