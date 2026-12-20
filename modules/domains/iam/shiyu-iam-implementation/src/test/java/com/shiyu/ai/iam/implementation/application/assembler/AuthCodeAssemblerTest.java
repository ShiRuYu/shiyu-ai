package com.shiyu.ai.iam.implementation.application.assembler;

import static org.junit.jupiter.api.Assertions.*;

import com.shiyu.ai.iam.implementation.api.request.AuthCodeRequest;
import com.shiyu.ai.iam.implementation.api.response.AuthCodeResponse;
import com.shiyu.ai.iam.implementation.domain.model.AuthCodeBO;

import org.junit.jupiter.api.Test;

/**
 * 验证 AuthCodeAssembler 对空输入返回空、非空时完整复制权限码字段。
 */
class AuthCodeAssemblerTest {
    @Test
    void handlesNullAndCopiesFields() {
        assertNull(AuthCodeAssembler.toBO(null));
        assertNull(AuthCodeAssembler.toResponse(null));

        AuthCodeRequest request = new AuthCodeRequest();
        request.setCode("agent.read");
        request.setName("Agent read");
        AuthCodeBO bo = AuthCodeAssembler.toBO(request);
        assertEquals("agent.read", bo.getCode());
        assertEquals("Agent read", bo.getName());
        bo.setId(3L);
        bo.setStatus(1);
        AuthCodeResponse response = AuthCodeAssembler.toResponse(bo);
        assertEquals(3L, response.getId());
        assertEquals("agent.read", response.getCode());
        assertEquals(1, response.getStatus());
    }
}
