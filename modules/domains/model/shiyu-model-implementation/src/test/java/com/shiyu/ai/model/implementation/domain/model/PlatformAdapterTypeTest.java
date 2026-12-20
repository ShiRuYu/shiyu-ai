package com.shiyu.ai.model.implementation.domain.model;

import com.shiyu.ai.model.contract.model.PlatformAdapterType;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * 验证平台适配器类型解析：空白默认 OpenAI 兼容、只接受支持的类型。
 */
class PlatformAdapterTypeTest {

    @Test
    void defaultsBlankValuesToOpenAiCompatible() {
        assertEquals(PlatformAdapterType.OPENAI_COMPATIBLE, PlatformAdapterType.parse(null));
        assertEquals(PlatformAdapterType.OPENAI_COMPATIBLE, PlatformAdapterType.parse(""));
        assertEquals(PlatformAdapterType.OPENAI_COMPATIBLE, PlatformAdapterType.parse("  "));
    }

    @Test
    void parsesOnlySupportedAdapterTypes() {
        assertEquals(PlatformAdapterType.OLLAMA, PlatformAdapterType.parse("ollama"));
    }
}
