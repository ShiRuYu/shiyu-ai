package com.shiyu.ai.common.foundation.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.shiyu.ai.common.foundation.enums.BizResultCode;

import org.junit.jupiter.api.Test;

/**
 * 验证统一响应体 Result 的成功/失败工厂方法。
 */
class ResultTest {

    @Test
    void successUsesSucCode() {
        Result<String> result = Result.success();

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getCode()).isEqualTo(200);
        assertThat(result.getMessage()).isEqualTo("成功");
        assertThat(result.getData()).isNull();
    }

    @Test
    void successCarriesData() {
        Result<String> result = Result.success("payload");

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getData()).isEqualTo("payload");
        assertThat(result.getCode()).isEqualTo(200);
    }

    @Test
    void successWithExplicitCode() {
        Result<String> result = Result.success(BizResultCode.SUC, "payload");

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getData()).isEqualTo("payload");
    }

    @Test
    void failUsesErrorCode() {
        Result<String> result = Result.fail();

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getCode()).isEqualTo(500);
        assertThat(result.getMessage()).isEqualTo("系统内部错误");
    }

    @Test
    void failWithMessageUsesBusinessErrorCode() {
        Result<String> result = Result.fail("自定义失败");

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getCode()).isEqualTo(10009);
        assertThat(result.getMessage()).isEqualTo("自定义失败");
    }

    @Test
    void failWithCodeAndData() {
        Result<Integer> result = Result.fail(BizResultCode.BAD_REQUEST, 42);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getCode()).isEqualTo(400);
        assertThat(result.getData()).isEqualTo(42);
        assertThat(result.getMessage()).isEqualTo("请求失败");
    }

    @Test
    void failWithStringSecondArgTreatsItAsMessage() {
        // 存在 fail(BizResultCode, T) 与 fail(BizResultCode, String) 两个重载，
        // 传 String 时按更具体的 message 重载解析，数据位为空。
        Result<String> result = Result.fail(BizResultCode.BAD_REQUEST, "自定义原因");

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getCode()).isEqualTo(400);
        assertThat(result.getData()).isNull();
        assertThat(result.getMessage()).isEqualTo("自定义原因");
    }

    @Test
    void traceIdComesFromMdc() {
        org.slf4j.MDC.put("traceId", "trace-123");
        try {
            assertThat(Result.success("payload").getTraceId()).isEqualTo("trace-123");
            assertThat(Result.fail("boom").getTraceId()).isEqualTo("trace-123");
        } finally {
            org.slf4j.MDC.remove("traceId");
        }
        assertThat(Result.success().getTraceId()).isNull();
    }

    @Test
    void commonSetsAllFields() {
        Result<String> result = Result.common("d", 200, "ok", "err", true);

        assertThat(result.getData()).isEqualTo("d");
        assertThat(result.getCode()).isEqualTo(200);
        assertThat(result.getMessage()).isEqualTo("ok");
        assertThat(result.getError()).isEqualTo("err");
        assertThat(result.isSuccess()).isTrue();
    }
}
