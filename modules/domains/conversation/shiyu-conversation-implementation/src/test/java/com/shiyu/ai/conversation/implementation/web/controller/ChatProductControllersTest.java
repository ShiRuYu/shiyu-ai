package com.shiyu.ai.conversation.implementation.web.controller;

import com.shiyu.ai.conversation.implementation.domain.chat.model.LorebookEntry;

import com.shiyu.ai.conversation.implementation.domain.chat.model.PromptTemplateVersion;

import com.shiyu.ai.conversation.implementation.domain.chat.model.CharacterCardV2;

import com.shiyu.ai.conversation.implementation.domain.chat.model.Persona;

import com.shiyu.ai.conversation.implementation.domain.chat.model.GroupChatAsset;

import com.shiyu.ai.conversation.implementation.domain.chat.model.GroupChat;

import com.shiyu.ai.conversation.implementation.domain.chat.codec.CharacterCardCodec;

import com.shiyu.ai.conversation.implementation.domain.chat.model.LorebookAsset;

import com.shiyu.ai.conversation.implementation.domain.chat.model.SpeakerPolicy;

import com.shiyu.ai.conversation.implementation.domain.chat.model.CharacterAsset;

import com.shiyu.ai.conversation.implementation.domain.chat.model.PersonaAsset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.conversation.contract.api.*;
import com.shiyu.ai.conversation.contract.model.*;
import com.shiyu.ai.conversation.implementation.application.*;
import com.shiyu.ai.conversation.implementation.application.ConversationService;
import com.shiyu.ai.conversation.implementation.application.GenerationRunner;
import com.shiyu.ai.conversation.implementation.domain.model.*;
import com.shiyu.ai.conversation.implementation.domain.port.*;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.conversation.implementation.web.support.imports.CharacterImportPreviewStore;
import com.shiyu.ai.kernel.context.TenantId;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 验证拆分后的五类聊天产品资源控制器仍按当前租户和用户处理原有端点。
 */
class ChatProductControllersTest {
    private final ChatProductRepository repository = mock(ChatProductRepository.class);
    private final ConversationRepository conversations = mock(ConversationRepository.class);
    private final ConversationService conversationService = mock(ConversationService.class);
    private final GenerationRunner generationRunner = mock(GenerationRunner.class);
    private final GenerationRepository generations = mock(GenerationRepository.class);
    private final CharacterImportPreviewStore previews = new CharacterImportPreviewStore();
    private final ChatProductCharacterController characterController =
            new ChatProductCharacterController(repository, previews);
    private final ChatProductPersonaController personaController =
            new ChatProductPersonaController(repository);
    private final ChatProductLorebookController lorebookController =
            new ChatProductLorebookController(repository);
    private final ChatProductPromptController promptController =
            new ChatProductPromptController(repository);
    private final ChatProductGroupController groupController =
            new ChatProductGroupController(
                    repository, conversations, conversationService, generationRunner, generations);
    private final CharacterCardV2 card =
            new CharacterCardV2(
                    null,
                    "Ava",
                    "desc",
                    "scene",
                    "hello",
                    List.of("user: hi"),
                    "system",
                    Map.of(),
                    2);
    private final Instant now = Instant.now();

    @BeforeEach
    void actor() {
        UserContext context = new UserContext();
        context.setUserId(8L);
        context.setCurrentTenantId(7L);
        context.setHomeTenantId(7L);
        UserContextHolder.setContext(context);
    }

    @AfterEach
    void clear() {
        UserContextHolder.clearContext();
    }

    @Test
    void characterPersonaLorebookAndImportEndpointsUseTenantActor() throws Exception {
        CharacterAsset character = new CharacterAsset("ch1", 7, 8, card, "PRIVATE", now, now);
        when(repository.saveCharacter(any())).thenReturn(character);
        ChatProductCharacterController.CharacterRequest request =
                new ChatProductCharacterController.CharacterRequest();
        request.card = card;
        assertEquals(character, characterController.createCharacter(request).getData());
        assertThrows(IllegalArgumentException.class, () -> characterController.createCharacter(null));
        request.card = new CharacterCardV2(null, "", null, null, null, null, null, null, 2);
        assertThrows(IllegalArgumentException.class, () -> characterController.createCharacter(request));
        when(repository.listCharacters(new TenantId(7), 8)).thenReturn(List.of(character));
        when(repository.findCharacterForAccess(new TenantId(7), 8, "ch1"))
                .thenReturn(Optional.of(character));
        assertEquals(1, characterController.characters().getData().size());
        assertEquals(character, characterController.character("ch1").getData());
        assertThrows(IllegalArgumentException.class, () -> characterController.character("missing"));
        characterController.deleteCharacter("ch1");
        assertArrayEquals(
                CharacterCardCodec.toPng(card, null), characterController.exportCharacter("ch1").getBody());

        byte[] json =
                CharacterCardCodec.toJson(card).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        MockMultipartFile jsonFile =
                new MockMultipartFile("file", "card.json", "application/json", json);
        var preview = characterController.previewCharacterImport(jsonFile).getData();
        assertNotNull(preview.token());
        when(repository.saveCharacter(any())).thenReturn(character);
        assertEquals(character, characterController.importCharacter(jsonFile, preview.token()).getData());
        assertThrows(
                IllegalArgumentException.class,
                () -> characterController.importCharacter(jsonFile, preview.token()));

        Persona persona = new Persona("p1", 8, "Ava", "student", "warm", "PRIVATE", Map.of());
        PersonaAsset personaAsset = new PersonaAsset("p1", 7, 8, persona, now, now);
        when(repository.savePersona(any())).thenReturn(personaAsset);
        assertEquals(personaAsset, personaController.createPersona(persona).getData());
        when(repository.listPersonas(new TenantId(7), 8)).thenReturn(List.of(personaAsset));
        when(repository.findPersona(new TenantId(7), 8, "p1"))
                .thenReturn(Optional.of(personaAsset));
        assertEquals(1, personaController.personas().getData().size());
        assertEquals(personaAsset, personaController.persona("p1").getData());
        personaController.deletePersona("p1");

        LorebookEntry entry =
                new LorebookEntry("l1", List.of("magic"), "context", 1, "before", 50, true);
        LorebookAsset lore = new LorebookAsset("l1", 7, 8, entry, now, now);
        when(repository.saveLorebook(any())).thenReturn(lore);
        assertEquals(lore, lorebookController.createLorebook(entry).getData());
        when(repository.listLorebooks(new TenantId(7), 8)).thenReturn(List.of(lore));
        when(repository.findLorebook(new TenantId(7), 8, "l1")).thenReturn(Optional.of(lore));
        assertEquals(1, lorebookController.lorebooks().getData().size());
        assertEquals(lore, lorebookController.lorebook("l1").getData());
        lorebookController.deleteLorebook("l1");
    }

    @Test
    void promptStudioValidatesVersionsVariablesAndRenders() {
        ChatProductPromptController.PromptRequest create = new ChatProductPromptController.PromptRequest();
        create.templateId = "welcome";
        create.version = 1;
        create.body = "Hello {{name}}";
        create.variableSchema = Map.of("name", "string");
        create.testCases = List.of("Hi {{name}}");
        PromptTemplateVersion draft =
                new PromptTemplateVersion(
                        "p1",
                        "welcome",
                        1,
                        "DRAFT",
                        create.body,
                        create.variableSchema,
                        create.testCases,
                        now,
                        null);
        when(repository.listPrompts(new TenantId(7), 8, "welcome")).thenReturn(List.of());
        when(repository.savePrompt(any(), eq(new TenantId(7L)), eq(8L))).thenReturn(draft);
        assertEquals(draft, promptController.createPrompt(create).getData());
        create.body = "{{undeclared}}";
        assertThrows(ResponseStatusException.class, () -> promptController.createPrompt(create));
        when(repository.listPrompts(new TenantId(7), 8, "welcome")).thenReturn(List.of(draft));
        create.body = draft.body();
        assertThrows(ResponseStatusException.class, () -> promptController.createPrompt(create));

        ChatProductPromptController.PublishRequest publish = new ChatProductPromptController.PublishRequest();
        publish.version = 1;
        PromptTemplateVersion published =
                new PromptTemplateVersion(
                        "p2",
                        "welcome",
                        2,
                        "PUBLISHED",
                        draft.body(),
                        draft.variableSchema(),
                        draft.testCases(),
                        now,
                        now);
        when(repository.savePrompt(any(), eq(new TenantId(7L)), eq(8L))).thenReturn(published);
        assertEquals(published, promptController.publishPrompt("welcome", publish).getData());
        publish.version = 0;
        assertThrows(
                ResponseStatusException.class, () -> promptController.publishPrompt("welcome", publish));

        when(repository.listPrompts(new TenantId(7), 8, "welcome"))
                .thenReturn(List.of(draft, published));
        ChatProductPromptController.DiffRequest diff = new ChatProductPromptController.DiffRequest();
        diff.fromVersion = 1;
        diff.toVersion = 2;
        assertNotNull(promptController.diffPrompt("welcome", diff).getData());
        ChatProductPromptController.PromptPreviewRequest preview =
                new ChatProductPromptController.PromptPreviewRequest();
        preview.body = "Hi {{name}}";
        preview.variables = Map.of("name", "Ava");
        assertEquals("Hi Ava", promptController.preview(preview).getData().rendered());
        ChatProductPromptController.PromptTestRequest test =
                new ChatProductPromptController.PromptTestRequest();
        test.version = 1;
        test.variables = Map.of("name", "Ava");
        assertEquals(
                List.of("Hi Ava"),
                promptController.testPrompt("welcome", test).getData().renderedCases());
    }

    @Test
    void promptDiffShowsBothRemovedAndAddedLines() {
        PromptTemplateVersion first = new PromptTemplateVersion(
                "v1", "welcome", 1, "DRAFT", "one\ntwo\nthree", Map.of(),
                List.of(), now, null);
        PromptTemplateVersion second = new PromptTemplateVersion(
                "v2", "welcome", 2, "DRAFT", "one\nTHREE", Map.of(),
                List.of(), now, null);
        when(repository.listPrompts(new TenantId(7), 8, "welcome"))
                .thenReturn(List.of(first, second));
        ChatProductPromptController.DiffRequest request = new ChatProductPromptController.DiffRequest();
        request.fromVersion = 1;
        request.toVersion = 2;
        assertEquals(List.of("- two", "+ THREE", "- three"),
                promptController.diffPrompt("welcome", request).getData().changes());
        request.fromVersion = 2;
        request.toVersion = 1;
        assertEquals(List.of("- THREE", "+ two", "+ three"),
                promptController.diffPrompt("welcome", request).getData().changes());
    }

    @Test
    void promptStudioRejectsMissingOrNonDraftSourceVersions() {
        PromptTemplateVersion published = new PromptTemplateVersion(
                "v1", "welcome", 1, "PUBLISHED", "ready", Map.of(),
                List.of("ready"), now, now);
        when(repository.listPrompts(new TenantId(7), 8, "welcome"))
                .thenReturn(List.of(published));
        ChatProductPromptController.PublishRequest publish = new ChatProductPromptController.PublishRequest();
        publish.version = 1;
        assertThrows(IllegalArgumentException.class,
                () -> promptController.publishPrompt("welcome", publish));
        assertThrows(ResponseStatusException.class,
                () -> promptController.publishPrompt("welcome", null));

        ChatProductPromptController.DiffRequest diff = new ChatProductPromptController.DiffRequest();
        diff.fromVersion = 1;
        diff.toVersion = 2;
        assertThrows(IllegalArgumentException.class,
                () -> promptController.diffPrompt("welcome", diff));
        diff.fromVersion = 2;
        diff.toVersion = 1;
        assertThrows(IllegalArgumentException.class,
                () -> promptController.diffPrompt("welcome", diff));
        diff.fromVersion = 0;
        assertThrows(ResponseStatusException.class,
                () -> promptController.diffPrompt("welcome", diff));
    }

    @Test
    void promptPreviewAndTestHandleEmptyVariablesWithoutInventingContent() {
        ChatProductPromptController.PromptPreviewRequest preview =
                new ChatProductPromptController.PromptPreviewRequest();
        assertEquals("", promptController.preview(preview).getData().rendered());
        assertEquals(List.of(), promptController.preview(preview).getData().variables());

        PromptTemplateVersion draft = new PromptTemplateVersion(
                "v1", "empty", 1, "DRAFT", "plain", Map.of(),
                List.of("plain"), now, null);
        when(repository.listPrompts(new TenantId(7), 8, "empty"))
                .thenReturn(List.of(draft));
        ChatProductPromptController.PromptTestRequest request =
                new ChatProductPromptController.PromptTestRequest();
        request.version = 1;
        assertEquals(List.of("plain"),
                promptController.testPrompt("empty", request).getData().renderedCases());
        request.version = 2;
        assertThrows(IllegalArgumentException.class,
                () -> promptController.testPrompt("empty", request));
        assertThrows(ResponseStatusException.class,
                () -> promptController.testPrompt("empty", null));
    }

    @Test
    void promptCreationRejectsIncompleteInputBeforeSaving() {
        ChatProductPromptController.PromptRequest request =
                new ChatProductPromptController.PromptRequest();
        request.body = "ready";
        assertThrows(IllegalArgumentException.class,
                () -> promptController.createPrompt(request));
        request.templateId = " ";
        assertThrows(IllegalArgumentException.class,
                () -> promptController.createPrompt(request));
        request.templateId = "ready";
        request.body = null;
        assertThrows(IllegalArgumentException.class,
                () -> promptController.createPrompt(request));
        verify(repository, never()).savePrompt(any(), any(), anyLong());
    }

    @Test
    void groupEndpointsPlanTurnsAndRejectInvalidRuns() {
        GroupChat.Participant ava = new GroupChat.Participant("ava", "Ava", "ch1");
        GroupChat group = new GroupChat("g1", "Study", List.of(ava), SpeakerPolicy.MANUAL, 2, 100);
        GroupChatAsset asset = new GroupChatAsset("g1", 7, 8, group, now, now);
        when(repository.saveGroup(any())).thenReturn(asset);
        ChatProductGroupController.GroupRequest request = new ChatProductGroupController.GroupRequest();
        request.name = "Study";
        request.participants = List.of(ava);
        request.speakerPolicy = SpeakerPolicy.MANUAL;
        assertEquals(asset, groupController.createGroup(request).getData());
        when(repository.listGroups(new TenantId(7), 8)).thenReturn(List.of(asset));
        when(repository.findGroup(new TenantId(7), 8, "g1")).thenReturn(Optional.of(asset));
        assertEquals(1, groupController.groups().getData().size());
        assertEquals(asset, groupController.group("g1").getData());
        ChatProductGroupController.TurnRequest turn = new ChatProductGroupController.TurnRequest();
        turn.requestedSpeakerId = "ava";
        assertEquals("ava", groupController.nextSpeaker("g1", turn).getData().participant().id());
        groupController.deleteGroup("g1");

        ChatProductGroupController.TurnRunRequest invalid = new ChatProductGroupController.TurnRunRequest();
        assertThrows(ResponseStatusException.class, () -> groupController.runTurn("g1", invalid));
        invalid.conversationId = "c1";
        invalid.content = "hello";
        when(conversations.findConversation("c1", new TenantId(7), 8)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> groupController.runTurn("g1", invalid));
        when(conversations.findConversation("c1", new TenantId(7), 8))
                .thenReturn(
                        Optional.of(
                                new Conversation(
                                        "c1",
                                        7,
                                        8,
                                        "chat",
                                        "Chat",
                                        ConversationStatus.ACTIVE,
                                        null,
                                        null,
                                        null,
                                        null,
                                        "OPENAI",
                                        "gpt",
                                        0,
                                        now,
                                        now)));
        when(generations.hasRunningConversation("c1", new TenantId(7), 8)).thenReturn(true);
        assertThrows(ResponseStatusException.class, () -> groupController.runTurn("g1", invalid));
    }

    @Test
    void startsGroupTurnAndReturnsExhaustedPlanWithoutStartingProvider() {
        GroupChat.Participant ava = new GroupChat.Participant("ava", "Ava", "ch1");
        GroupChat group =
                new GroupChat("g1", "Study", List.of(ava), SpeakerPolicy.ROUND_ROBIN, 1, 100);
        GroupChatAsset asset = new GroupChatAsset("g1", 7, 8, group, now, now);
        when(repository.findGroup(new TenantId(7), 8, "g1")).thenReturn(Optional.of(asset));
        Conversation conversation =
                new Conversation(
                        "c1",
                        7,
                        8,
                        "chat",
                        "Chat",
                        ConversationStatus.ACTIVE,
                        null,
                        null,
                        null,
                        null,
                        "OPENAI",
                        "gpt",
                        0,
                        now,
                        now);
        when(conversations.findConversation("c1", new TenantId(7), 8))
                .thenReturn(Optional.of(conversation));
        when(generations.hasRunningConversation("c1", new TenantId(7), 8)).thenReturn(false);
        GenerationRun completed =
                new GenerationRun(
                        "old",
                        "c1",
                        "m",
                        null,
                        "ava",
                        "OPENAI",
                        "gpt",
                        GenerationStatus.COMPLETED,
                        0,
                        10,
                        0,
                        null,
                        1,
                        false,
                        0,
                        now,
                        now);
        when(generations.listConversation("c1", new TenantId(7), 8, 1000))
                .thenReturn(List.of(completed));
        ChatProductGroupController.TurnRunRequest exhausted = new ChatProductGroupController.TurnRunRequest();
        exhausted.conversationId = "c1";
        exhausted.content = "next";
        assertTrue(groupController.runTurn("g1", exhausted).getData().decision().exhausted());
        verifyNoInteractions(conversationService, generationRunner);

        GroupChat open =
                new GroupChat("g2", "Study", List.of(ava), SpeakerPolicy.ROUND_ROBIN, 2, 100);
        when(repository.findGroup(new TenantId(7), 8, "g2"))
                .thenReturn(Optional.of(new GroupChatAsset("g2", 7, 8, open, now, now)));
        when(generations.listConversation("c1", new TenantId(7), 8, 1000)).thenReturn(List.of());
        when(conversations.findConversation("c1", new TenantId(7), 8))
                .thenReturn(Optional.of(conversation));
        GenerationRun created =
                new GenerationRun(
                        "g-new",
                        "c1",
                        "m1",
                        null,
                        "ava",
                        "OPENAI",
                        "gpt",
                        GenerationStatus.CREATED,
                        0,
                        0,
                        0,
                        null,
                        -1,
                        false,
                        0,
                        now,
                        now);
        when(conversationService.createMessageGeneration(
                        eq(conversation),
                        eq("next"),
                        eq("OPENAI"),
                        eq("gpt"),
                        isNull(),
                        eq("group.turn:c1"),
                        isNull(),
                        isNull(),
                        anyString(),
                        anyString(),
                        eq("ava")))
                .thenReturn(created);
        exhausted = new ChatProductGroupController.TurnRunRequest();
        exhausted.conversationId = "c1";
        exhausted.content = "next";
        assertEquals("g-new", groupController.runTurn("g2", exhausted).getData().generationId());
        verify(conversationService)
                .createMessageGeneration(
                        eq(conversation),
                        eq("next"),
                        eq("OPENAI"),
                        eq("gpt"),
                        isNull(),
                        eq("group.turn:c1"),
                        isNull(),
                        isNull(),
                        anyString(),
                        anyString(),
                        eq("ava"));
        verify(generationRunner).start(created, new TenantId(7), 8);
    }

    @Test
    void coversPngImportExportPromptEdgeCasesAndAdmissionErrors() throws Exception {
        byte[] png = CharacterCardCodec.toPng(card, null);
        MockMultipartFile pngFile = new MockMultipartFile("file", "card.png", "image/png", png);
        var pngPreview = characterController.previewCharacterImport(pngFile).getData();
        assertNotNull(pngPreview.card());
        CharacterAsset storedPng = new CharacterAsset("png", 7, 8, card, "PRIVATE", png, now, now);
        when(repository.saveCharacter(any())).thenReturn(storedPng);
        assertEquals(storedPng, characterController.importCharacter(pngFile, pngPreview.token()).getData());
        when(repository.findCharacterForAccess(new TenantId(7), 8, "png"))
                .thenReturn(Optional.of(storedPng));
        assertArrayEquals(png, characterController.exportCharacter("png").getBody());

        ChatProductPromptController.PromptRequest publishedRequest =
                new ChatProductPromptController.PromptRequest();
        publishedRequest.templateId = "published";
        publishedRequest.version = 1;
        publishedRequest.status = "PUBLISHED";
        publishedRequest.body = "hello";
        publishedRequest.testCases = List.of();
        publishedRequest.variableSchema = Map.of();
        when(repository.listPrompts(new TenantId(7), 8, "published")).thenReturn(List.of());
        when(repository.savePrompt(any(), eq(new TenantId(7L)), eq(8L)))
                .thenAnswer(inv -> inv.getArgument(0));
        assertEquals("PUBLISHED", promptController.createPrompt(publishedRequest).getData().status());

        ChatProductPromptController.PromptPreviewRequest preview =
                new ChatProductPromptController.PromptPreviewRequest();
        assertEquals("", promptController.preview(preview).getData().rendered());
        ChatProductPromptController.PromptTestRequest test =
                new ChatProductPromptController.PromptTestRequest();
        assertThrows(ResponseStatusException.class, () -> promptController.testPrompt("published", test));
        test.version = 1;
        when(repository.listPrompts(new TenantId(7), 8, "published"))
                .thenReturn(
                        List.of(
                                new PromptTemplateVersion(
                                        "p",
                                        "published",
                                        1,
                                        "DRAFT",
                                        "{{x}}",
                                        Map.of("x", "string"),
                                        List.of("{{x}}"),
                                        now,
                                        null)));
        assertEquals(
                List.of("{{x}}"),
                promptController.testPrompt("published", test).getData().renderedCases());

        ChatProductPromptController.DiffRequest diff = new ChatProductPromptController.DiffRequest();
        diff.fromVersion = 1;
        diff.toVersion = 2;
        PromptTemplateVersion from =
                new PromptTemplateVersion(
                        "p1", "published", 1, "DRAFT", "same\nold", Map.of(), List.of(), now, null);
        PromptTemplateVersion to =
                new PromptTemplateVersion(
                        "p2",
                        "published",
                        2,
                        "DRAFT",
                        "same\nnew\nextra",
                        Map.of(),
                        List.of(),
                        now,
                        null);
        when(repository.listPrompts(new TenantId(7), 8, "published")).thenReturn(List.of(from, to));
        assertEquals(3, promptController.diffPrompt("published", diff).getData().changes().size());

        when(repository.findGroup(new TenantId(7), 8, "g1"))
                .thenReturn(
                        Optional.of(
                                new GroupChatAsset(
                                        "g1",
                                        7,
                                        8,
                                        new GroupChat(
                                                "g1",
                                                "Study",
                                                List.of(
                                                        new GroupChat.Participant(
                                                                "ava", "Ava", "ch1")),
                                                SpeakerPolicy.ROUND_ROBIN,
                                                2,
                                                100),
                                        now,
                                        now)));
        assertNotNull(groupController.nextSpeaker("g1", null).getData());
        assertThrows(IllegalArgumentException.class, () -> groupController.group("missing"));
    }

    @Test
    void rejectsMissingModelAndMapsGenerationAdmissionConflict() {
        GroupChat.Participant ava = new GroupChat.Participant("ava", "Ava", "ch1");
        GroupChat group =
                new GroupChat("g3", "Study", List.of(ava), SpeakerPolicy.ROUND_ROBIN, 2, 100);
        when(repository.findGroup(new TenantId(7), 8, "g3"))
                .thenReturn(Optional.of(new GroupChatAsset("g3", 7, 8, group, now, now)));
        Conversation noModel =
                new Conversation(
                        "c3",
                        7,
                        8,
                        "chat",
                        "Chat",
                        ConversationStatus.ACTIVE,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        0,
                        now,
                        now);
        when(conversations.findConversation("c3", new TenantId(7), 8))
                .thenReturn(Optional.of(noModel));
        when(generations.hasRunningConversation("c3", new TenantId(7), 8)).thenReturn(false);
        when(generations.listConversation("c3", new TenantId(7), 8, 1000)).thenReturn(List.of());
        ChatProductGroupController.TurnRunRequest request = new ChatProductGroupController.TurnRunRequest();
        request.conversationId = "c3";
        request.content = "hello";
        assertThrows(ResponseStatusException.class, () -> groupController.runTurn("g3", request));
    }

    @Test
    void coversGroupTurnValidationPlatformOverridesAndAdmissionFailures() {
        GroupChat.Participant ava = new GroupChat.Participant("ava", "Ava", "ch1");
        GroupChat group =
                new GroupChat("g4", "Study", List.of(ava), SpeakerPolicy.ROUND_ROBIN, 3, 100);
        GroupChatAsset asset = new GroupChatAsset("g4", 7, 8, group, now, now);
        Conversation conversation =
                new Conversation(
                        "c4",
                        7,
                        8,
                        "chat",
                        "Chat",
                        ConversationStatus.ACTIVE,
                        null,
                        null,
                        null,
                        null,
                        "OPENAI",
                        "gpt",
                        0,
                        now,
                        now);
        when(repository.findGroup(new TenantId(7), 8, "g4")).thenReturn(Optional.of(asset));
        when(conversations.findConversation("c4", new TenantId(7), 8))
                .thenReturn(Optional.of(conversation));
        when(generations.hasRunningConversation("c4", new TenantId(7), 8)).thenReturn(false);
        GenerationRun ignoredFailed =
                new GenerationRun(
                        "failed",
                        "c4",
                        "m",
                        null,
                        "ava",
                        "OPENAI",
                        "gpt",
                        GenerationStatus.FAILED,
                        0,
                        4,
                        0,
                        "ERR",
                        1,
                        false,
                        0,
                        now,
                        now);
        GenerationRun ignoredNoSpeaker =
                new GenerationRun(
                        "no-speaker",
                        "c4",
                        "m",
                        null,
                        null,
                        "OPENAI",
                        "gpt",
                        GenerationStatus.COMPLETED,
                        0,
                        5,
                        0,
                        null,
                        1,
                        false,
                        0,
                        now,
                        now);
        when(generations.listConversation("c4", new TenantId(7), 8, 1000))
                .thenReturn(List.of(ignoredFailed, ignoredNoSpeaker));

        ChatProductGroupController.TurnRunRequest missingContent =
                new ChatProductGroupController.TurnRunRequest();
        missingContent.conversationId = "c4";
        assertThrows(ResponseStatusException.class, () -> groupController.runTurn("g4", missingContent));
        ChatProductGroupController.TurnRunRequest explicit = new ChatProductGroupController.TurnRunRequest();
        explicit.conversationId = "c4";
        explicit.content = "hello";
        explicit.platform = "ANTHROPIC";
        explicit.model = "claude";
        GenerationRun run =
                new GenerationRun(
                        "run4",
                        "c4",
                        "m4",
                        null,
                        "ava",
                        "ANTHROPIC",
                        "claude",
                        GenerationStatus.CREATED,
                        0,
                        0,
                        0,
                        null,
                        -1,
                        false,
                        0,
                        now,
                        now);
        when(conversationService.createMessageGeneration(
                        eq(conversation),
                        eq("hello"),
                        eq("ANTHROPIC"),
                        eq("claude"),
                        isNull(),
                        eq("group.turn:c4"),
                        isNull(),
                        isNull(),
                        anyString(),
                        anyString(),
                        eq("ava")))
                .thenReturn(run);
        assertEquals("run4", groupController.runTurn("g4", explicit).getData().generationId());
        verify(generationRunner).start(run, new TenantId(7), 8);

        when(conversationService.createMessageGeneration(
                        eq(conversation),
                        eq("boom"),
                        eq("ANTHROPIC"),
                        eq("claude"),
                        isNull(),
                        eq("group.turn:c4"),
                        isNull(),
                        isNull(),
                        anyString(),
                        anyString(),
                        eq("ava")))
                .thenThrow(new IllegalStateException("duplicate"));
        explicit.content = "boom";
        assertThrows(ResponseStatusException.class, () -> groupController.runTurn("g4", explicit));

        when(conversationService.createMessageGeneration(
                        eq(conversation),
                        eq("missing latest"),
                        eq("ANTHROPIC"),
                        eq("claude"),
                        isNull(),
                        eq("group.turn:c4"),
                        isNull(),
                        isNull(),
                        anyString(),
                        anyString(),
                        eq("ava")))
                .thenThrow(new IllegalArgumentException("conversation not found"));
        explicit.content = "missing latest";
        assertThrows(IllegalArgumentException.class, () -> groupController.runTurn("g4", explicit));

        when(conversationService.createMessageGeneration(
                        eq(conversation),
                        eq("quota"),
                        eq("ANTHROPIC"),
                        eq("claude"),
                        isNull(),
                        eq("group.turn:c4"),
                        isNull(),
                        isNull(),
                        anyString(),
                        anyString(),
                        eq("ava")))
                .thenReturn(run);
        doThrow(
                        new com.shiyu.ai.conversation.implementation.application
                                .GenerationAdmissionException("QUOTA_EXCEEDED"))
                .when(generationRunner)
                .start(run, new TenantId(7), 8);
        explicit.content = "quota";
        assertThrows(ResponseStatusException.class, () -> groupController.runTurn("g4", explicit));
        assertThrows(IllegalArgumentException.class, () -> groupController.runTurn("missing", explicit));
    }
}
