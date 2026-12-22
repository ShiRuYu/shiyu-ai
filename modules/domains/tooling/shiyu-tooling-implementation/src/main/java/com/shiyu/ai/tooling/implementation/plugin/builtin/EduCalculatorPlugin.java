package com.shiyu.ai.tooling.implementation.plugin.builtin;

import com.shiyu.ai.tooling.contract.plugin.spi.Plugin;

/** 内置教育计算器插件：随应用分发，市场安装时直接实例化，不下载外部 JAR。 */
public class EduCalculatorPlugin implements Plugin {
    @Override public String getId() { return "edu-calculator"; }
    @Override public String getName() { return "教育计算器"; }
    @Override public String getVersion() { return "1.0.0"; }
}
