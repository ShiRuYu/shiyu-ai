package com.shiyu.ai.common.storage.web;

import static org.assertj.core.api.Assertions.assertThat;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.common.storage.vector.*;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 验证 文件 Controller 安全 相关功能、边界条件、异常路径和协作行为。
 */
@Tag("dev")
class FileControllerSecurityTest {

    @Test
    void protectsFileWriteOperationsWithDedicatedPermissions() throws NoSuchMethodException {
        SaCheckPermission uploadPermission =
                FileController.class
                        .getMethod("upload", MultipartFile.class)
                        .getAnnotation(SaCheckPermission.class);
        SaCheckPermission deletePermission =
                FileController.class
                        .getMethod("delete", String.class)
                        .getAnnotation(SaCheckPermission.class);

        assertThat(uploadPermission).isNotNull();
        assertThat(uploadPermission.value()).containsExactly("file:upload");
        assertThat(deletePermission).isNotNull();
        assertThat(deletePermission.value()).containsExactly("file:delete");
    }

    @Test
    void protectsFileReadOperationsWithDedicatedPermission() throws NoSuchMethodException {
        SaCheckPermission configPermission =
                FileController.class.getMethod("config").getAnnotation(SaCheckPermission.class);
        SaCheckPermission listPermission =
                FileController.class.getMethod("list").getAnnotation(SaCheckPermission.class);
        SaCheckPermission downloadPermission =
                FileController.class
                        .getMethod("download", String.class)
                        .getAnnotation(SaCheckPermission.class);

        assertThat(configPermission).isNotNull();
        assertThat(configPermission.value()).containsExactly("file:list");
        assertThat(listPermission).isNotNull();
        assertThat(listPermission.value()).containsExactly("file:list");
        // 下载以前是唯一没有权限注解的端点：同租户任意登录用户都能读任意文件。
        assertThat(downloadPermission).isNotNull();
        assertThat(downloadPermission.value()).containsExactly("file:download");
    }

    @Test
    void exposesFileListingAsTheCollectionResource() throws NoSuchMethodException {
        GetMapping mapping = FileController.class.getMethod("list").getAnnotation(GetMapping.class);

        assertThat(mapping).isNotNull();
        assertThat(mapping.value()).isEmpty();
        assertThat(mapping.path()).isEmpty();
    }
}
