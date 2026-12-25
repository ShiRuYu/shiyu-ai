package com.shiyu.ai.conversation.implementation.web.support.imports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.conversation.contract.api.*;
import com.shiyu.ai.conversation.contract.model.*;
import com.shiyu.ai.conversation.implementation.application.*;
import com.shiyu.ai.conversation.implementation.domain.chat.model.CharacterCardV2;
import com.shiyu.ai.conversation.implementation.domain.chat.codec.ConversationExchangeCodec;
import com.shiyu.ai.conversation.implementation.domain.model.*;
import com.shiyu.ai.conversation.implementation.domain.port.*;
import com.shiyu.ai.kernel.context.TenantId;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 验证导入预览存储：会话/角色预览绑定租户与载荷且单次使用、空白 token 被拒、过期预览清理。
 */
class ImportPreviewStoreTest {

    private static TenantId tenant(long value) {
        return new TenantId(value);
    }

    @Test
    void conversationPreviewIsBoundToTenantOwnerFormatAndPayloadAndIsSingleUse() {
        ConversationImportPreviewStore store = new ConversationImportPreviewStore();
        List<ConversationExchangeCodec.ImportedMessage> messages =
                List.of(new ConversationExchangeCodec.ImportedMessage("USER", "hello"));
        ConversationImportPreviewStore.Preview preview =
                store.issue(tenant(9), 7, "md", "payload", messages);

        assertEquals(messages, store.consume(tenant(9), 7, preview.token(), "markdown", "payload"));
        assertThrows(
                IllegalArgumentException.class,
                () -> store.consume(tenant(9), 7, preview.token(), "markdown", "payload"));

        ConversationImportPreviewStore.Preview wrong =
                store.issue(tenant(9), 7, "jsonl", "payload", messages);
        assertThrows(
                IllegalArgumentException.class,
                () -> store.consume(tenant(8), 7, wrong.token(), "jsonl", "payload"));
        ConversationImportPreviewStore.Preview swapped =
                store.issue(tenant(9), 7, "jsonl", "payload", messages);
        assertThrows(
                IllegalArgumentException.class,
                () -> store.consume(tenant(9), 7, swapped.token(), "jsonl", "other"));
        ConversationImportPreviewStore.Preview wrongOwner =
                store.issue(tenant(9), 7, "jsonl", "payload", messages);
        assertThrows(
                IllegalArgumentException.class,
                () -> store.consume(tenant(9), 8, wrongOwner.token(), "jsonl", "payload"));
        ConversationImportPreviewStore.Preview wrongFormat =
                store.issue(tenant(9), 7, "jsonl", "payload", messages);
        assertThrows(
                IllegalArgumentException.class,
                () -> store.consume(tenant(9), 7, wrongFormat.token(), "md", "payload"));
        ConversationImportPreviewStore.Preview nullFormat =
                store.issue(tenant(9), 7, null, "payload", messages);
        assertEquals(messages, store.consume(tenant(9), 7, nullFormat.token(), null, "payload"));
    }

    @Test
    void characterPreviewIsBoundToTenantUserFilenameAndBytes() {
        CharacterImportPreviewStore store = new CharacterImportPreviewStore();
        CharacterCardV2 card =
                new CharacterCardV2(
                        null, "teacher", null, null, null, List.of(), null, Map.of(), 0);
        byte[] payload = {1, 2, 3};
        CharacterImportPreviewStore.Preview preview =
                store.issue(tenant(9), 7, payload, "card.png", card);

        assertEquals(card, store.consume(tenant(9), 7, preview.token(), payload, "card.png"));
        assertThrows(
                IllegalArgumentException.class,
                () -> store.consume(tenant(9), 7, preview.token(), payload, "card.png"));
        assertThrows(
                IllegalArgumentException.class,
                () -> store.consume(tenant(9), 7, " ", payload, "card.png"));

        CharacterImportPreviewStore.Preview wrong =
                store.issue(tenant(9), 7, payload, "card.png", card);
        assertThrows(
                IllegalArgumentException.class,
                () -> store.consume(tenant(9), 8, wrong.token(), payload, "card.png"));
        CharacterImportPreviewStore.Preview changed =
                store.issue(tenant(9), 7, payload, "card.png", card);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        store.consume(
                                tenant(9), 7, changed.token(), new byte[] {3, 2, 1}, "card.png"));
        CharacterImportPreviewStore.Preview renamed =
                store.issue(tenant(9), 7, payload, "card.png", card);
        assertThrows(
                IllegalArgumentException.class,
                () -> store.consume(tenant(9), 7, renamed.token(), payload, "other.png"));
    }

    @Test
    void rejectsBlankTokensAndExpiresAndBoundsPendingPreviews() {
        AtomicLong nanos = new AtomicLong();
        ConversationImportPreviewStore store = new ConversationImportPreviewStore(nanos::get);
        assertThrows(
                IllegalArgumentException.class,
                () -> store.consume(tenant(9), 7, " ", "jsonl", "payload"));
        for (int i = 0; i < 1100; i++) {
            store.issue(tenant(9), 7, "jsonl", "payload", List.of());
        }
        store.entries.cleanUp();
        assertTrue(store.entries.estimatedSize() <= 1000);
        nanos.set(TimeUnit.MINUTES.toNanos(11));
        store.entries.cleanUp();
        assertEquals(0, store.entries.estimatedSize());
    }
}
