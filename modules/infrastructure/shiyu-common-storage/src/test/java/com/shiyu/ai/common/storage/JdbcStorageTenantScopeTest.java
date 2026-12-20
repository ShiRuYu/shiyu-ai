package com.shiyu.ai.common.storage;

import com.shiyu.ai.common.storage.metadata.JdbcStorageMetadataStore;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.TenantId;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

/**
 * 验证 JDBC 存储租户范围：缺失或不匹配的租户范围在访问对象前即被拒。
 */
class JdbcStorageTenantScopeTest {
    @Test
    void rejectsMissingAndMismatchedScopesBeforeAccessingObjects() throws Exception {
        var jdbc = mock(JdbcTemplate.class);
        var dataSource = mock(DataSource.class, RETURNS_DEEP_STUBS);
        when(dataSource.getConnection().getMetaData().getDatabaseProductName()).thenReturn("H2");
        when(jdbc.getDataSource()).thenReturn(dataSource);
        var store = new JdbcStorageMetadataStore(jdbc);
        clearInvocations(jdbc);
        TenantScope.clear();
        try {
            assertThrows(IllegalStateException.class, () -> store.markObjectDeleted(1L, "key"));
            TenantScope.set(new TenantId(2));
            assertThrows(IllegalArgumentException.class, () -> store.markObjectDeleted(1L, "key"));
            verifyNoInteractions(jdbc);
        } finally {
            TenantScope.clear();
        }
    }
}
