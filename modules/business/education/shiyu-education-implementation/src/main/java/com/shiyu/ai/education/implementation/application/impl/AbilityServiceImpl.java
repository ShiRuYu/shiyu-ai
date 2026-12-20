package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.education.implementation.application.AbilityService;
import com.shiyu.ai.education.implementation.domain.AbilityValue;
import com.shiyu.ai.education.implementation.domain.BloomTaxonomy;
import com.shiyu.ai.education.implementation.domain.model.AbilityBO;
import com.shiyu.ai.education.implementation.domain.port.repository.AbilityRepository;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 按学生与知识点维护 Bloom 六维能力分（记忆、理解、应用、分析、评价、创造）。
 * <p>所有读写以 actor 的租户标识限定范围且 actor 不得为空；更新按单维公式增分并重算加权综合掌握度，无记录时先建零分记录再落库。
 */
@Slf4j
@Service
public class AbilityServiceImpl implements AbilityService {

    /**
     * 能力分仓储，按租户、学生、知识点读写六维分数与综合掌握度。
     */
    private final AbilityRepository abilityRepository;

    /**
     * 注入能力分仓储。
     *
     * @param abilityRepository 能力分仓储
     */
    public AbilityServiceImpl(AbilityRepository abilityRepository) {
        this.abilityRepository = abilityRepository;
    }

    /**
     * 取某学生在某知识点上的六维能力分；无记录时返回六维全零、更新时间为当前时刻的空值，不落库。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @param knowledgeId 知识点主键
     * @return 六维分数与最后更新时间；无记录时为全零空值
     */
    @Override
    public AbilityValue get(ActorContext actor, Long studentId, Long knowledgeId) {
        requireActor(actor);
        AbilityBO d =
                abilityRepository.selectByStudentAndKnowledge(
                        actor.tenantId(), studentId, knowledgeId);
        return d != null ? fromDO(d) : AbilityValue.empty(studentId, knowledgeId);
    }

    /**
     * 按一次作答结果更新单个 Bloom 维度的分数，并重算综合掌握度后落库。
     * <p>新分 = 当前分 + (100 - 当前分) × accuracy × 0.1，上限截断为 100；综合掌握度按记忆 0.15、理解 0.20、应用 0.25、分析
     * 0.20、评价 0.10、创造 0.10 加权。无记录时先以六维零分新建再插入，有记录则更新；同时刷新最后更新时间。本方法不校验 accuracy 的取值范围。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定读写范围
     * @param studentId 学生主键
     * @param knowledgeId 知识点主键
     * @param dimension 本次作答对应的 Bloom 维度，只更新这一维
     * @param accuracy 本次作答正确率，按比例代入增分公式
     */
    @Override
    public void update(
            ActorContext actor,
            Long studentId,
            Long knowledgeId,
            BloomTaxonomy dimension,
            double accuracy) {
        requireActor(actor);
        AbilityBO d =
                abilityRepository.selectByStudentAndKnowledge(
                        actor.tenantId(), studentId, knowledgeId);
        boolean isNew = false;
        if (d == null) {
            d = new AbilityBO();
            d.setStudentId(studentId);
            d.setKnowledgeId(knowledgeId);
            d.setRemember(0.0);
            d.setUnderstand(0.0);
            d.setApply(0.0);
            d.setAnalyze(0.0);
            d.setEvaluate(0.0);
            d.setCreateScore(0.0);
            isNew = true;
        }

        double current = getScore(d, dimension);
        double updated = current + (100 - current) * accuracy * 0.1;
        updated = Math.min(100, updated);

        setScore(d, dimension, updated);
        d.setOverallMastery(
                d.getRemember() * 0.15
                        + d.getUnderstand() * 0.20
                        + d.getApply() * 0.25
                        + d.getAnalyze() * 0.20
                        + d.getEvaluate() * 0.10
                        + d.getCreateScore() * 0.10);
        d.setLastUpdate(LocalDateTime.now());

        if (isNew) {
            abilityRepository.insert(actor.tenantId(), d);
        } else {
            abilityRepository.update(actor.tenantId(), d);
        }

        log.info(
                "能力值更新: studentIdPresent={}, knowledgeIdPresent={}, dimension={}, score={}",
                studentId != null,
                knowledgeId != null,
                dimension,
                updated);
    }

    private double getScore(AbilityBO d, BloomTaxonomy dim) {
        return switch (dim) {
            case REMEMBER -> d.getRemember();
            case UNDERSTAND -> d.getUnderstand();
            case APPLY -> d.getApply();
            case ANALYZE -> d.getAnalyze();
            case EVALUATE -> d.getEvaluate();
            case CREATE -> d.getCreateScore();
        };
    }

    private void setScore(AbilityBO d, BloomTaxonomy dim, double score) {
        switch (dim) {
            case REMEMBER -> d.setRemember(score);
            case UNDERSTAND -> d.setUnderstand(score);
            case APPLY -> d.setApply(score);
            case ANALYZE -> d.setAnalyze(score);
            case EVALUATE -> d.setEvaluate(score);
            case CREATE -> d.setCreateScore(score);
        }
    }

    private AbilityValue fromDO(AbilityBO d) {
        return new AbilityValue(
                d.getStudentId(),
                d.getKnowledgeId(),
                d.getRemember(),
                d.getUnderstand(),
                d.getApply(),
                d.getAnalyze(),
                d.getEvaluate(),
                d.getCreateScore(),
                d.getLastUpdate());
    }

    private static void requireActor(ActorContext actor) {
        java.util.Objects.requireNonNull(actor, "actor must not be null");
    }
}
