package com.shiyu.ai.knowledge.implementation.application.service;

import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.CreateSpaceRequest;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.DifficultyLevelView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.DifficultyScaleView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.MemberRequest;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.MemberView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceRole;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.UpdateSpaceRequest;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeAuditService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceMemberBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeChunkRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDifficultyScaleRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocRelationRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeSpaceRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRelationRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 知识空间实现：空间 CRUD、成员授权与访问校验的落点；编码租户内唯一，创建者自动为 ADMIN，默认空间不
 * 可删、非空空间不可删，成员替换后至少保留一名 ADMIN，变更均写审计。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeSpaceServiceImpl implements KnowledgeSpaceService {

    private static final Set<String> ACCESS_MODES = Set.of("PRIVATE", "TENANT");
    private static final Set<String> REVIEW_MODES = Set.of("DIRECT", "OPTIONAL", "REQUIRED");
    private static final Set<String> BINDING_MODES = Set.of("OPTIONAL", "REQUIRED");
    private static final Set<String> PRINCIPAL_TYPES = Set.of("USER", "ROLE");
    /**
     * 默认领域编码，空间未指定领域时使用。
     */
    private static final String GENERAL_DOMAIN = "GENERAL";

    /**
     * 空间与成员仓储。
     */
    private final KnowledgeSpaceRepository repository;
    /**
     * 知识点仓储，删除前查空间是否为空、默认空间归集存量数据。
     */
    private final KnowledgeRepository knowledgeRepository;
    /**
     * 知识点关系仓储，默认空间归集存量关系。
     */
    private final KnowledgeRelationRepository relationRepository;
    /**
     * 文档仓储，删除前查空间是否为空、默认空间归集存量文档。
     */
    private final KnowledgeDocumentRepository documentRepository;
    /**
     * 难度量表仓储，读取量表与等级定义。
     */
    private final KnowledgeDifficultyScaleRepository difficultyScaleRepository;
    /**
     * 文档绑定仓储，默认空间归集存量绑定。
     */
    private final KnowledgeDocRelationRepository docRelationRepository;
    /**
     * 切片仓储，默认空间归集存量切片。
     */
    private final KnowledgeChunkRepository chunkRepository;
    /**
     * 审计服务，记录空间创建/更新/删除/成员替换。
     */
    private final KnowledgeAuditService auditService;

    /**
     * 默认空间编码，配置 shiyu.knowledge.default-space-code，缺省 default。
     */
    @Value("${shiyu.knowledge.default-space-code:default}")
    private String defaultSpaceCode = "default";


    @Override
    @Transactional(rollbackFor = Exception.class)
    public SpaceView ensureDefaultSpace(ActorContext actor) {
        requireActor(actor);
        KnowledgeSpaceBO existing =
                repository.findSpaceByTenantAndCode(actor.tenantId(), defaultSpaceCode);
        if (existing != null) {
            if (existing.getDomainCode() == null || existing.getDomainCode().isBlank()) {
                existing.setDomainCode(GENERAL_DOMAIN);
                repository.updateSpace(actor.tenantId(), existing);
            }
            assignLegacyData(actor.tenantId(), existing.getId());
            return toView(existing);
        }
        KnowledgeSpaceBO space = new KnowledgeSpaceBO();
        space.setTenantId(actor.tenantId().value());
        space.setCode(defaultSpaceCode);
        space.setDomainCode(GENERAL_DOMAIN);
        space.setName("默认知识空间");
        space.setDescription("兼容既有知识点、文档和教育关联的默认空间");
        space.setAccessMode("TENANT");
        space.setReviewMode("DIRECT");
        space.setBindingMode("OPTIONAL");
        space.setDifficultyScaleId(1L);
        applyDefaults(space);
        repository.insertSpace(actor.tenantId(), space);
        assignLegacyData(actor.tenantId(), space.getId());
        auditService.record(actor, space.getId(), "SPACE", space.getId(), "CREATE_DEFAULT", null);
        return toView(space);
    }

    /**
     * 事务内为新租户初始化默认空间：已存在同编码空间时直接返回；否则建 TENANT 访问、DIRECT 审核的通
     * 用空间并套用分块等默认值。
     *
     * @param tenantId 待初始化的租户标识，为空时抛业务异常
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void initializeTenantDefaults(TenantId tenantId) {
        if (tenantId == null) {
            throw new ServiceException("tenantId must not be null");
        }
        if (repository.findSpaceByTenantAndCode(tenantId, defaultSpaceCode) != null) {
            return;
        }
        KnowledgeSpaceBO space = new KnowledgeSpaceBO();
        space.setTenantId(tenantId.value());
        space.setCode(defaultSpaceCode);
        space.setDomainCode(GENERAL_DOMAIN);
        space.setName("企业通用知识空间");
        space.setDescription("租户默认的企业通用知识空间");
        space.setAccessMode("TENANT");
        space.setReviewMode("DIRECT");
        applyDefaults(space);
        repository.insertSpace(tenantId, space);
    }

    /**
     * 先校验 VIEWER 权限再按租户取空间并转视图；空间不存在时抛业务异常。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 空间标识
     * @return 空间视图
     */
    @Override
    public SpaceView get(ActorContext actor, Long id) {
        requireAccess(id, SpaceRole.VIEWER, actor);
        KnowledgeSpaceBO space = requireSpace(actor, id);
        return toView(space);
    }

    /**
     * 校验 VIEWER 权限后取空间绑定的难度量表及其等级列表；量表未配置或失效时抛业务异常。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param spaceId 知识空间标识
     * @return 难度量表视图，含等级数与各等级标签/说明
     */
    @Override
    public DifficultyScaleView difficultyScale(ActorContext actor, Long spaceId) {
        requireAccess(spaceId, SpaceRole.VIEWER, actor);
        KnowledgeSpaceBO space = requireSpace(actor, spaceId);
        var scale =
                difficultyScaleRepository.findScale(actor.tenantId(), space.getDifficultyScaleId());
        if (scale == null) {
            throw new ServiceException("知识空间未配置有效的难度量表");
        }
        List<DifficultyLevelView> levels =
                difficultyScaleRepository.findLevels(actor.tenantId(), scale.getId()).stream()
                        .map(
                                level ->
                                        new DifficultyLevelView(
                                                level.getLevel(),
                                                level.getLabel(),
                                                level.getDescription()))
                        .toList();
        return new DifficultyScaleView(
                scale.getId(),
                scale.getCode(),
                scale.getName(),
                scale.getDescription(),
                scale.getLevelCount(),
                levels);
    }

    /**
     * 不带领域过滤的分页查询，转交五参重载（domainCode 传空）。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param keyword 空间名称或编码关键字，为空时不过滤
     * @return 当前页可见空间视图与总条数（总条数为权限过滤后计数）
     */
    @Override
    public PageData<SpaceView> page(ActorContext actor, int pageNum, int pageSize, String keyword) {
        return page(actor, pageNum, pageSize, keyword, null);
    }

    /**
     * 按关键字与领域编码分页查操作者可见空间：先求可见空间标识集合（平台管理员不限定），
     * 再在数据库层按集合过滤分页，总条数为过滤后计数；领域编码规范化大写并校验格式。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param keyword 空间名称或编码关键字，为空时不过滤
     * @param domainCode 领域编码过滤，为空时不过滤
     * @return 当前页可见空间视图与总条数（总条数为权限过滤后计数）
     */
    @Override
    public PageData<SpaceView> page(
            ActorContext actor, int pageNum, int pageSize, String keyword, String domainCode) {
        requireActor(actor);
        String normalizedDomain = normalizeDomainCode(domainCode, null);
        PageData<KnowledgeSpaceBO> page =
                repository.pageSpacesByTenant(
                        actor.tenantId(),
                        PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize),
                        keyword,
                        normalizedDomain,
                        visibleSpaceIds(actor));
        return new PageData<>(
                page.getItems().stream().map(this::toView).toList(), page.getTotal());
    }

    /**
     * 求操作者可查看的空间标识集合：平台管理员返回 null 表示不限定；其余经仓储在数据库层
     * 求 TENANT 模式空间与用户/当前角色成员授权（VIEWER 及以上）空间的并集。
     *
     * @param context 操作者上下文，含租户、用户、当前角色与平台管理员标记
     * @return 可见空间标识列表；平台管理员为 null，无可见空间时为空列表
     */
    @Override
    public List<Long> visibleSpaceIds(ActorContext context) {
        requireActor(context);
        if (context.platformAdmin()) {
            return null;
        }
        List<String> acceptedRoles =
                java.util.Arrays.stream(SpaceRole.values())
                        .filter(role -> role.includes(SpaceRole.VIEWER))
                        .map(Enum::name)
                        .toList();
        Long roleId = context.activeRoleId() == null ? null : context.activeRoleId().value();
        return repository.findVisibleSpaceIds(
                context.tenantId(), context.userId().value(), roleId, acceptedRoles);
    }

    /**
     * 事务内创建空间：编码规范化后校验租户内唯一，未填模式与分块参数取默认（
     * PRIVATE/OPTIONAL/HEADING/800/100 等），插入后把创建者设为唯一初始 ADMIN 成员并写 CREATE 审计。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param request 空间定义：编码、名称、领域、访问/审核/绑定模式、量表与嵌入/重排/分块配置
     * @return 新建空间的视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SpaceView create(ActorContext actor, CreateSpaceRequest request) {
        requireActor(actor);
        String code = normalizeCode(request.code());
        if (repository.findSpaceByTenantAndCode(actor.tenantId(), code) != null) {
            throw new ServiceException("知识空间编码已存在: " + code);
        }
        KnowledgeSpaceBO space = new KnowledgeSpaceBO();
        space.setTenantId(actor.tenantId().value());
        space.setCode(code);
        space.setDomainCode(normalizeDomainCode(request.domainCode(), GENERAL_DOMAIN));
        space.setName(request.name().trim());
        space.setDescription(request.description());
        space.setAccessMode(normalizeEnum(request.accessMode(), "PRIVATE", ACCESS_MODES, "访问模式"));
        space.setReviewMode(normalizeEnum(request.reviewMode(), "OPTIONAL", REVIEW_MODES, "审核模式"));
        space.setDifficultyScaleId(
                request.difficultyScaleId() == null ? 1L : request.difficultyScaleId());
        space.setBindingMode(
                normalizeEnum(request.bindingMode(), "OPTIONAL", BINDING_MODES, "binding mode"));
        space.setEmbeddingProfile(defaultText(request.embeddingProfile(), "default"));
        space.setRerankProfile(defaultText(request.rerankProfile(), "default"));
        space.setChunkStrategy(
                defaultText(request.chunkStrategy(), "HEADING").toUpperCase(Locale.ROOT));
        space.setChunkSize(request.chunkSize() == null ? 800 : request.chunkSize());
        space.setChunkOverlap(request.chunkOverlap() == null ? 100 : request.chunkOverlap());
        space.setActiveIndexVersion(0L);
        space.setStatus(1);
        space.setDelFlag(0);
        repository.insertSpace(actor.tenantId(), space);

        KnowledgeSpaceMemberBO owner = new KnowledgeSpaceMemberBO();
        owner.setTenantId(actor.tenantId().value());
        owner.setSpaceId(space.getId());
        owner.setPrincipalType("USER");
        owner.setPrincipalId(actor.userId().value());
        owner.setSpaceRole("ADMIN");
        owner.setStatus(1);
        owner.setDelFlag(0);
        repository.replaceMembers(actor.tenantId(), space.getId(), List.of(owner));
        auditService.record(actor, space.getId(), "SPACE", space.getId(), "CREATE", request);
        return toView(space);
    }

    /**
     * 事务内更新空间：校验 ADMIN 权限后仅覆盖请求中非空字段，枚举字段校验取值并大写规范化，落库后写
     * UPDATE 审计。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 空间标识
     * @param request 待更新字段，为空的字段保持原值
     * @return 更新后的空间视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SpaceView update(ActorContext actor, Long id, UpdateSpaceRequest request) {
        requireAccess(id, SpaceRole.ADMIN, actor);
        KnowledgeSpaceBO space = requireSpace(actor, id);
        if (request.name() != null && !request.name().isBlank()) {
            space.setName(request.name().trim());
        }
        if (request.description() != null) {
            space.setDescription(request.description());
        }
        if (request.domainCode() != null) {
            space.setDomainCode(normalizeDomainCode(request.domainCode(), null));
        }
        if (request.accessMode() != null) {
            space.setAccessMode(normalizeEnum(request.accessMode(), null, ACCESS_MODES, "访问模式"));
        }
        if (request.reviewMode() != null) {
            space.setReviewMode(normalizeEnum(request.reviewMode(), null, REVIEW_MODES, "审核模式"));
        }
        if (request.difficultyScaleId() != null) {
            space.setDifficultyScaleId(request.difficultyScaleId());
        }
        if (request.bindingMode() != null) {
            space.setBindingMode(
                    normalizeEnum(request.bindingMode(), null, BINDING_MODES, "binding mode"));
        }
        if (request.embeddingProfile() != null) {
            space.setEmbeddingProfile(request.embeddingProfile());
        }
        if (request.rerankProfile() != null) {
            space.setRerankProfile(request.rerankProfile());
        }
        if (request.chunkStrategy() != null) {
            space.setChunkStrategy(request.chunkStrategy().toUpperCase(Locale.ROOT));
        }
        if (request.chunkSize() != null) {
            space.setChunkSize(request.chunkSize());
        }
        if (request.chunkOverlap() != null) {
            space.setChunkOverlap(request.chunkOverlap());
        }
        if (request.status() != null) {
            space.setStatus(request.status());
        }
        repository.updateSpace(actor.tenantId(), space);
        auditService.record(actor, id, "SPACE", id, "UPDATE", request);
        return toView(space);
    }

    /**
     * 事务内删除空间：校验 ADMIN 权限；默认空间拒绝删除，仍含知识点或文档的空间拒绝删除；删除后写
     * DELETE 审计。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 空间标识
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(ActorContext actor, Long id) {
        requireAccess(id, SpaceRole.ADMIN, actor);
        KnowledgeSpaceBO space = requireSpace(actor, id);
        if (defaultSpaceCode.equals(space.getCode())) {
            throw new ServiceException("默认知识空间不能删除");
        }
        boolean hasKnowledge = !knowledgeRepository.findBySpace(actor.tenantId(), id).isEmpty();
        boolean hasDocuments = !documentRepository.findBySpace(actor.tenantId(), id).isEmpty();
        if (hasKnowledge || hasDocuments) {
            throw new ServiceException("知识空间仍包含知识点或文档，请先删除内容后再删除空间");
        }
        repository.deleteSpace(actor.tenantId(), id);
        auditService.record(actor, id, "SPACE", id, "DELETE", null);
    }

    /**
     * 校验 ADMIN 权限后列出空间成员授权并转视图。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param spaceId 知识空间标识
     * @return 成员列表，含主体类型、主体标识与空间角色
     */
    @Override
    public List<MemberView> members(ActorContext actor, Long spaceId) {
        requireAccess(spaceId, SpaceRole.ADMIN, actor);
        return repository.findMembers(actor.tenantId(), spaceId).stream()
                .map(
                        member ->
                                new MemberView(
                                        member.getId(),
                                        member.getSpaceId(),
                                        member.getPrincipalType(),
                                        member.getPrincipalId(),
                                        member.getSpaceRole()))
                .toList();
    }

    /**
     * 事务内全量替换成员：校验 ADMIN 权限，逐条校验主体类型（USER/ROLE）与角色合法性，替换结果无
     * ADMIN 时拒绝；落库后写 REPLACE_MEMBERS 审计。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param spaceId 知识空间标识
     * @param requests 替换后的成员列表，为空时因无管理员被拒绝
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void replaceMembers(ActorContext actor, Long spaceId, List<MemberRequest> requests) {
        requireAccess(spaceId, SpaceRole.ADMIN, actor);
        List<KnowledgeSpaceMemberBO> members = new ArrayList<>();
        for (MemberRequest request : requests == null ? List.<MemberRequest>of() : requests) {
            String principalType = request.principalType().toUpperCase(Locale.ROOT);
            if (!PRINCIPAL_TYPES.contains(principalType)) {
                throw new ServiceException("不支持的授权主体: " + principalType);
            }
            SpaceRole role;
            try {
                role = SpaceRole.valueOf(request.spaceRole().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new ServiceException("不支持的空间角色: " + request.spaceRole());
            }
            KnowledgeSpaceMemberBO member = new KnowledgeSpaceMemberBO();
            member.setTenantId(actor.tenantId().value());
            member.setSpaceId(spaceId);
            member.setPrincipalType(principalType);
            member.setPrincipalId(request.principalId());
            member.setSpaceRole(role.name());
            member.setStatus(1);
            member.setDelFlag(0);
            members.add(member);
        }
        if (members.stream().noneMatch(member -> "ADMIN".equals(member.getSpaceRole()))) {
            throw new ServiceException("知识空间至少需要一个管理员");
        }
        repository.replaceMembers(actor.tenantId(), spaceId, members);
        auditService.record(actor, spaceId, "SPACE", spaceId, "REPLACE_MEMBERS", requests);
    }

    /**
     * 访问校验：空间须属于操作者租户；平台管理员放行，TENANT 模式空间对租户成员开放 VIEWER，其余按用
     * 户或当前角色的成员授权判断等级是否达到 minimumRole，不满足抛业务异常。
     *
     * @param spaceId 知识空间标识
     * @param minimumRole 要求的最低空间角色
     * @param context 操作者上下文，含租户、用户、当前角色与平台管理员标记
     */
    @Override
    public void requireAccess(Long spaceId, SpaceRole minimumRole, ActorContext context) {
        if (context == null) {
            throw new ServiceException("当前租户上下文不存在");
        }
        com.shiyu.ai.kernel.context.TenantId tenantId = context.tenantId();
        KnowledgeSpaceBO space = repository.findSpaceByTenant(tenantId, spaceId);
        if (space == null) {
            throw new ServiceException("知识空间不存在或不属于当前租户: " + spaceId);
        }
        if (context.platformAdmin()) {
            return;
        }
        if (minimumRole == SpaceRole.VIEWER && "TENANT".equals(space.getAccessMode())) {
            return;
        }
        List<String> acceptedRoles =
                java.util.Arrays.stream(SpaceRole.values())
                        .filter(role -> role.includes(minimumRole))
                        .map(Enum::name)
                        .toList();
        Long roleId = context.activeRoleId() == null ? null : context.activeRoleId().value();
        if (repository.hasMember(tenantId, spaceId, "USER", context.userId().value(), acceptedRoles)
                || repository.hasMember(tenantId, spaceId, "ROLE", roleId, acceptedRoles)) {
            return;
        }
        throw new ServiceException("无权访问该知识空间");
    }

    /**
     * 取租户内全部启用空间，逐个试 VIEWER 校验，过滤无权空间后转视图；
     * 非无权类异常（空间不存在/租户不匹配等配置错误）记 warn 后上抛，不静默过滤。
     *
     * @param context 操作者上下文，含租户与用户身份
     * @return 可访问空间的视图列表
     */
    @Override
    public List<SpaceView> accessibleSpaces(ActorContext context) {
        requireActor(context);
        return repository.findActiveSpacesByTenant(context.tenantId()).stream()
                .filter(
                        space -> {
                            try {
                                requireAccess(space.getId(), SpaceRole.VIEWER, context);
                                return true;
                            } catch (ServiceException exception) {
                                if ("无权访问该知识空间".equals(exception.getMessage())) {
                                    return false;
                                }
                                log.warn(
                                        "accessibleSpaces check failed: tenantId={},"
                                                + " spaceId={}, userId={}",
                                        context.tenantId(),
                                        space.getId(),
                                        context.userId(),
                                        exception);
                                throw exception;
                            }
                        })
                .map(this::toView)
                .toList();
    }

    private KnowledgeSpaceBO requireSpace(ActorContext actor, Long id) {
        requireActor(actor);
        KnowledgeSpaceBO space = repository.findSpaceByTenant(actor.tenantId(), id);
        if (space == null) {
            throw new ServiceException("知识空间不存在: " + id);
        }
        return space;
    }

    private void assignLegacyData(com.shiyu.ai.kernel.context.TenantId tenantId, Long spaceId) {
        knowledgeRepository.assignDefaultSpace(tenantId, spaceId);
        relationRepository.assignDefaultSpace(tenantId, spaceId);
        documentRepository.assignDefaultSpace(tenantId, spaceId);
        docRelationRepository.assignDefaultSpace(tenantId, spaceId);
        chunkRepository.assignDefaultSpace(tenantId, spaceId);
    }

    private void applyDefaults(KnowledgeSpaceBO space) {
        space.setBindingMode("OPTIONAL");
        space.setEmbeddingProfile("default");
        space.setRerankProfile("default");
        space.setChunkStrategy("HEADING");
        space.setChunkSize(800);
        space.setChunkOverlap(100);
        space.setActiveIndexVersion(0L);
        space.setDifficultyScaleId(1L);
        space.setStatus(1);
        space.setDelFlag(0);
    }

    private void requireActor(ActorContext actor) {
        if (actor == null) throw new ServiceException("当前租户或用户上下文不存在");
    }

    private String normalizeCode(String code) {
        return code.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "-");
    }

    private String normalizeEnum(
            String value, String defaultValue, Set<String> values, String label) {
        String normalized =
                value == null || value.isBlank() ? defaultValue : value.toUpperCase(Locale.ROOT);
        if (normalized == null || !values.contains(normalized)) {
            throw new ServiceException(label + "不合法: " + value);
        }
        return normalized;
    }

    private String normalizeDomainCode(String value, String defaultValue) {
        String normalized =
                value == null || value.isBlank()
                        ? defaultValue
                        : value.trim().toUpperCase(Locale.ROOT);
        if (normalized == null) {
            return null;
        }
        if (!normalized.matches("[A-Z][A-Z0-9_-]{0,31}")) {
            throw new ServiceException("业务域编码不合法: " + value);
        }
        return normalized;
    }

    private String defaultText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private SpaceView toView(KnowledgeSpaceBO space) {
        return new SpaceView(
                space.getId(),
                space.getCode(),
                space.getDomainCode(),
                space.getName(),
                space.getDescription(),
                space.getAccessMode(),
                space.getReviewMode(),
                space.getBindingMode(),
                space.getDifficultyScaleId(),
                space.getEmbeddingProfile(),
                space.getRerankProfile(),
                space.getChunkStrategy(),
                space.getChunkSize(),
                space.getChunkOverlap(),
                space.getActiveIndexVersion(),
                space.getStatus(),
                space.getCreateTime(),
                space.getUpdateTime());
    }
}
