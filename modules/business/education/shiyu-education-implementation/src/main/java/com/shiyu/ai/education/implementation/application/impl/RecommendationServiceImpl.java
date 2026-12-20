package com.shiyu.ai.education.implementation.application.impl;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.education.implementation.application.QuestionService;
import com.shiyu.ai.education.implementation.application.RecommendationService;
import com.shiyu.ai.education.implementation.application.ResourceService;
import com.shiyu.ai.education.implementation.application.ReviewService;
import com.shiyu.ai.education.implementation.domain.model.AbilityBO;
import com.shiyu.ai.education.implementation.domain.model.StudentBO;
import com.shiyu.ai.education.implementation.domain.port.repository.AbilityRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.StudentRepository;
import com.shiyu.ai.education.implementation.persistence.dataobject.ResourceKnowledgeDO;
import com.shiyu.ai.education.implementation.persistence.mapper.ResourceKnowledgeMapper;
import com.shiyu.ai.education.implementation.web.dto.*;
import com.shiyu.ai.education.implementation.web.dto.QuestionResponse;
import com.shiyu.ai.education.implementation.web.dto.ResourceResponse;
import com.shiyu.ai.education.implementation.web.dto.ReviewTaskResponse;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.api.KnowledgePointPort;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 以综合掌握度低于 60 的薄弱知识点为依据，生成知识点、题目、学习资源与到期复习四类推荐，并可打包为混合推荐。
 * <p>知识点推荐与题目推荐只依赖能力分；资源推荐另行校验学生状态、年级与学科匹配，任一前置条件不满足时返回空列表。轻量构造（仅能力仓储、题目服务、复习服务）下资源推荐恒为空。所有查询以
 * actor 的租户标识限定范围。
 */
@Slf4j
@Service
public class RecommendationServiceImpl implements RecommendationService {

    /**
     * 能力分仓储，提供学生各知识点的综合掌握度，薄弱判定与排序都以它为准。
     */
    private final AbilityRepository abilityRepository;
    /**
     * 题目服务，按知识点取题供题目推荐挑选。
     */
    private final QuestionService questionService;
    /**
     * 复习服务，提供今日到期复习任务供复习推荐转换。
     */
    private final ReviewService reviewService;
    private final ResourceService resourceService;
    private final StudentRepository studentRepository;
    private final ResourceKnowledgeMapper resourceKnowledgeMapper;
    private final KnowledgePointPort knowledgePointPort;

    @Autowired
    public RecommendationServiceImpl(
            AbilityRepository abilityRepository,
            QuestionService questionService,
            ReviewService reviewService,
            ResourceService resourceService,
            StudentRepository studentRepository,
            ResourceKnowledgeMapper resourceKnowledgeMapper,
            KnowledgePointPort knowledgePointPort) {
        this.abilityRepository = abilityRepository;
        this.questionService = questionService;
        this.reviewService = reviewService;
        this.resourceService = resourceService;
        this.studentRepository = studentRepository;
        this.resourceKnowledgeMapper = resourceKnowledgeMapper;
        this.knowledgePointPort = knowledgePointPort;
    }

    /** 保留轻量构造方式，供现有单元测试及直接调用方使用。 */
    RecommendationServiceImpl(
            AbilityRepository abilityRepository,
            QuestionService questionService,
            ReviewService reviewService) {
        this(abilityRepository, questionService, reviewService, null, null, null, null);
    }

    /**
     * 推荐掌握度最低的薄弱知识点。
     * <p>只取综合掌握度低于 60 的知识点，按掌握度升序截取；推荐理由固定为 WEAK_POINT，分数为 100 减掌握度整数部分且不低于 0；知识点名称未回填，恒为 null。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @param topK 最多返回条数
     * @return 薄弱知识点推荐列表，最薄弱的在前
     */
    @Override
    public List<KnowledgeRecommendResponse> recommendKnowledge(
            ActorContext actor, Long studentId, int topK) {
        List<AbilityBO> all = abilityRepository.selectByStudent(actor.tenantId(), studentId);
        return all.stream()
                .filter(a -> a.getOverallMastery() != null && a.getOverallMastery() < 60)
                .sorted(Comparator.comparingDouble(AbilityBO::getOverallMastery))
                .limit(topK)
                .map(
                        a ->
                                new KnowledgeRecommendResponse(
                                        a.getKnowledgeId(),
                                        null,
                                        a.getOverallMastery(),
                                        "WEAK_POINT",
                                        "掌握度偏低，建议加强学习",
                                        Math.max(0, 100 - a.getOverallMastery().intValue())))
                .collect(Collectors.toList());
    }

    /**
     * 为薄弱知识点推荐练习题，按知识点薄弱程度依次凑满条数。
     * <p>只取真正关联该薄弱知识点的题，某知识点下无题时不拿其它知识点的题充数，因此结果可能少于期望条数甚至为空。目标难度为掌握度低于 40 时取 1、否则取 2，
     * 题目按与目标难度的接近程度排序，题目难度为空时按目标难度计；推荐分数为 100 减目标难度乘 20，理由固定为 WEAK_POINT_PRACTICE。
     * 同一题关联多个薄弱知识点时可能重复出现，不去重。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @param count 期望返回条数，凑满即停
     * @return 题目推荐列表，薄弱知识点越靠前其题目越靠前
     */
    @Override
    public List<QuestionRecommendResponse> recommendQuestions(
            ActorContext actor, Long studentId, int count) {
        // 最薄弱的知识点优先。
        List<AbilityBO> weak =
                abilityRepository.selectByStudent(actor.tenantId(), studentId).stream()
                        .filter(a -> a.getOverallMastery() != null && a.getOverallMastery() < 60)
                        .sorted(Comparator.comparingDouble(AbilityBO::getOverallMastery))
                        .toList();
        if (weak.isEmpty()) return List.of();

        List<QuestionRecommendResponse> result = new ArrayList<>();
        for (AbilityBO a : weak) {
            if (result.size() >= count) break;
            int difficulty = a.getOverallMastery() < 40 ? 1 : 2;
            // 只取真正关联该薄弱知识点的题；该知识点下无题时不拿别的知识点题充数。
            List<QuestionResponse> matched =
                    new ArrayList<>(
                            questionService.listByKnowledgeId(actor, a.getKnowledgeId()));
            // 难度作为二次排序：越接近该薄弱点目标难度的题越靠前。
            matched.sort(
                    Comparator.comparingInt(
                            q ->
                                    Math.abs(
                                            (q.difficulty() == null ? difficulty : q.difficulty())
                                                    - difficulty)));
            for (QuestionResponse q : matched) {
                if (result.size() >= count) break;
                result.add(
                        new QuestionRecommendResponse(
                                q.id(),
                                q.title(),
                                q.type(),
                                q.difficulty(),
                                a.getKnowledgeId(),
                                null,
                                "WEAK_POINT_PRACTICE",
                                "基于薄弱知识点推荐",
                                100 - difficulty * 20));
            }
        }
        return result;
    }

    /**
     * 为薄弱知识点推荐学习资源，并做年级与学科的双重匹配。
     * <p>条数非正、学生主键或 actor 或租户为空、任一可选依赖缺失（轻量构造）时返回空列表；学生不存在、状态不为 1 或年级为空时同样返回空。薄弱知识点取综合掌握度低于 60
     * 者，同一知识点多条能力记录取最低掌握度；知识点须出现在学生的教育知识点清单中且分类非空。候选资源须经状态为 1 且未删除的关联挂到薄弱知识点上，年级与学生年级相等，
     * 学科编码与知识点分类在去空白、转大写后相等。候选按掌握度升序、关联排序号升序（空值靠后）、资源主键、知识点主键排序，同一资源只保留首次出现；分数为 100
     * 减掌握度四舍五入后截断到 0 至 100，理由固定为 WEAK_POINT_RESOURCE。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @param topK 最多返回条数
     * @return 学习资源推荐列表，最薄弱知识点对应的资源在前；前置条件不满足时为空列表
     */
    @Override
    public List<ResourceRecommendResponse> recommendResources(
            ActorContext actor, Long studentId, int topK) {
        if (topK <= 0
                || studentId == null
                || actor == null
                || actor.tenantId() == null
                || resourceService == null
                || studentRepository == null
                || resourceKnowledgeMapper == null
                || knowledgePointPort == null) {
            return List.of();
        }

        StudentBO student = studentRepository.selectById(actor.tenantId(), studentId);
        if (student == null
                || !Integer.valueOf(1).equals(student.getStatus())
                || student.getGrade() == null) {
            return List.of();
        }

        List<AbilityBO> abilities = abilityRepository.selectByStudent(actor.tenantId(), studentId);
        if (abilities == null || abilities.isEmpty()) return List.of();

        Map<Long, Double> weakestMasteryByKnowledge = new HashMap<>();
        for (AbilityBO ability : abilities) {
            if (ability == null
                    || ability.getKnowledgeId() == null
                    || ability.getOverallMastery() == null
                    || ability.getOverallMastery() >= 60) {
                continue;
            }
            weakestMasteryByKnowledge.merge(
                    ability.getKnowledgeId(), ability.getOverallMastery(), Math::min);
        }
        if (weakestMasteryByKnowledge.isEmpty()) return List.of();

        Map<Long, KnowledgeResponse> knowledgeById = new HashMap<>();
        List<KnowledgeResponse> knowledgePoints = knowledgePointPort.listStudentEducationPoints(actor);
        if (knowledgePoints == null || knowledgePoints.isEmpty()) return List.of();
        for (KnowledgeResponse knowledge : knowledgePoints) {
            if (knowledge != null
                    && knowledge.id() != null
                    && weakestMasteryByKnowledge.containsKey(knowledge.id())
                    && normalizeSubject(knowledge.category()) != null) {
                knowledgeById.putIfAbsent(knowledge.id(), knowledge);
            }
        }
        if (knowledgeById.isEmpty()) return List.of();

        List<ResourceResponse> resources = resourceService.listAll(actor);
        if (resources == null || resources.isEmpty()) return List.of();
        Map<Long, ResourceResponse> resourceById = new HashMap<>();
        for (ResourceResponse resource : resources) {
            if (resource != null && resource.id() != null) {
                resourceById.putIfAbsent(resource.id(), resource);
            }
        }
        if (resourceById.isEmpty()) return List.of();

        List<ResourceKnowledgeDO> associations =
                resourceKnowledgeMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", actor.tenantId().value())
                                .eq("status", 1)
                                .eq("del_flag", 0)
                                .in("knowledge_id", knowledgeById.keySet()));
        if (associations == null || associations.isEmpty()) return List.of();

        List<ResourceCandidate> candidates = new ArrayList<>();
        for (ResourceKnowledgeDO association : associations) {
            if (association == null
                    || association.getResourceId() == null
                    || association.getKnowledgeId() == null) {
                continue;
            }
            ResourceResponse resource = resourceById.get(association.getResourceId());
            KnowledgeResponse knowledge = knowledgeById.get(association.getKnowledgeId());
            if (resource == null
                    || knowledge == null
                    || !Objects.equals(student.getGrade(), resource.grade())
                    || !Objects.equals(
                            normalizeSubject(knowledge.category()),
                            normalizeSubject(resource.subjectCode()))) {
                continue;
            }
            candidates.add(
                    new ResourceCandidate(
                            resource,
                            knowledge,
                            weakestMasteryByKnowledge.get(association.getKnowledgeId()),
                            association.getSortOrder()));
        }

        candidates.sort(
                Comparator.comparingDouble(ResourceCandidate::mastery)
                        .thenComparing(
                                candidate ->
                                        candidate.sortOrder() == null
                                                ? Integer.MAX_VALUE
                                                : candidate.sortOrder())
                        .thenComparing(candidate -> candidate.resource().id())
                        .thenComparing(candidate -> candidate.knowledge().id()));

        List<ResourceRecommendResponse> recommendations = new ArrayList<>();
        Set<Long> recommendedResourceIds = new HashSet<>();
        for (ResourceCandidate candidate : candidates) {
            ResourceResponse resource = candidate.resource();
            if (!recommendedResourceIds.add(resource.id())) continue;
            int score = (int) Math.round(100 - candidate.mastery());
            recommendations.add(
                    new ResourceRecommendResponse(
                            resource.id(),
                            resource.name(),
                            resource.type(),
                            candidate.knowledge().id(),
                            candidate.knowledge().name(),
                            "WEAK_POINT_RESOURCE",
                            "基于薄弱知识点推荐学习资源",
                            Math.max(0, Math.min(100, score))));
            if (recommendations.size() >= topK) break;
        }
        return List.copyOf(recommendations);
    }

    private static String normalizeSubject(String subject) {
        return subject == null || subject.isBlank()
                ? null
                : subject.strip().toUpperCase(Locale.ROOT);
    }
    /** 保存推荐资源及其关联知识、掌握度和排序信息，供候选资源排序使用。 */

    private record ResourceCandidate(
            ResourceResponse resource,
            KnowledgeResponse knowledge,
            double mastery,
            Integer sortOrder) {}

    /**
     * 把今日到期复习任务转成推荐条目。
     * <p>取今日任务的前若干条，理由固定为 REVIEW、分数固定为 80；条目的首字段填的是知识点主键而非题目主键，题干、题型、难度与知识点字段均为空。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @param count 最多转换的今日任务条数
     * @return 由今日复习任务转换的推荐列表
     */
    @Override
    public List<QuestionRecommendResponse> recommendReviewTasks(
            ActorContext actor, Long studentId, int count) {
        List<ReviewTaskResponse> tasks = reviewService.listTodayTasks(actor, studentId);
        return tasks.stream()
                .limit(count)
                .map(
                        t ->
                                new QuestionRecommendResponse(
                                        t.knowledgeId(),
                                        null,
                                        null,
                                        null,
                                        null,
                                        null,
                                        "REVIEW",
                                        "到期复习任务",
                                        80))
                .collect(Collectors.toList());
    }

    /**
     * 打包四类推荐：薄弱知识点 5 条、练习题 10 条、学习资源 5 条、到期复习 5 条。
     * <p>总体建议原样透传，本方法不生成建议文案；生成时间为当前毫秒时间戳。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @param overallAdvice 总体建议文案，原样放入结果
     * @return 含四类推荐、总体建议与生成时间的混合推荐
     */
    @Override
    public HybridRecommendResponse hybridRecommend(
            ActorContext actor, Long studentId, String overallAdvice) {
        List<KnowledgeRecommendResponse> knowledgeTop = recommendKnowledge(actor, studentId, 5);
        List<QuestionRecommendResponse> questionTop = recommendQuestions(actor, studentId, 10);
        List<ResourceRecommendResponse> resourceTop = recommendResources(actor, studentId, 5);
        List<QuestionRecommendResponse> reviewTop = recommendReviewTasks(actor, studentId, 5);

        return new HybridRecommendResponse(
                studentId,
                knowledgeTop,
                questionTop,
                resourceTop,
                reviewTop,
                overallAdvice,
                System.currentTimeMillis());
    }

    /**
     * 列出综合掌握度低于 60 的薄弱知识点主键。
     * <p>不排序、不去重，顺序与重复情况取决于能力记录本身。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @return 薄弱知识点主键列表
     */
    @Override
    public List<Long> getWeakKnowledgeIds(ActorContext actor, Long studentId) {
        return abilityRepository.selectByStudent(actor.tenantId(), studentId).stream()
                .filter(a -> a.getOverallMastery() != null && a.getOverallMastery() < 60)
                .map(AbilityBO::getKnowledgeId)
                .collect(Collectors.toList());
    }
}
