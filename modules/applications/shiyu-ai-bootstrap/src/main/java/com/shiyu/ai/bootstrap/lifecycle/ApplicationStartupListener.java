package com.shiyu.ai.bootstrap.lifecycle;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

/**
 * 应用就绪后打印本地访问地址：OpenAPI JSON 与 H2 控制台；classpath 含 springdoc UI 时
 * 另打印 Swagger UI 地址，否则提示该 UI 仅在启用 api-docs-ui profile 时提供。
 */
@Slf4j
@Component
public class ApplicationStartupListener implements CommandLineRunner {

    /**
     * HTTP 服务端口（server.port，默认 8080），仅用于拼装日志中的地址。
     */
    @Value("${server.port:8080}")
    private Integer serverPort;

    /**
     * 打印启动成功横幅与各本地地址；是否打印 Swagger UI 地址取决于 SwaggerUiHome 是否在 classpath。
     *
     * @param args 命令行参数，本方法不使用。
     */
    @Override
    public void run(String... args) {
        log.info("========================================");
        log.info("应用启动成功！");
        log.info("OpenAPI JSON 地址: http://localhost:{}/v3/api-docs", serverPort);
        // api-docs-ui 是 Maven profile，启用时才引入 springdoc UI 依赖；
        // 用 UI 专属类是否在 classpath 上判断，而不用 Spring profile。
        if (ClassUtils.isPresent(
                "org.springdoc.webmvc.ui.SwaggerUiHome",
                ApplicationStartupListener.class.getClassLoader())) {
            log.info("API 文档 UI 地址: http://localhost:{}/swagger-ui/index.html", serverPort);
        } else {
            log.info("API 文档 UI 仅在启用 api-docs-ui profile 时提供");
        }
        log.info("H2 控制台地址: http://localhost:{}/h2", serverPort);
        log.info("========================================");
    }
}
