package com.shiyu.ai.common.mybatis.handler;

import com.shiyu.ai.common.foundation.domain.BaseEntity;

import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.function.Supplier;

/**
 * MyBatis-Flex insert/update 监听：为 BaseEntity 补齐为空的审计字段——insert 补
 * createBy/createTime/updateBy/updateTime，update 只补 updateBy/updateTime；
 * 已显式设置的值不覆盖（如系统任务预置的 "system"）。操作人由装配层注入的
 * 供应器提供（持久化监听不直接读 HTTP 线程上下文，架构规则禁止），
 * 供应器缺失或返回空时填 "unknown"。
 */
@Slf4j
public class AuditFieldListener
        implements com.mybatisflex.annotation.InsertListener,
                com.mybatisflex.annotation.UpdateListener {

    /** 操作人供应器：由装配层提供当前操作人标识，可为 null（恒 unknown）。 */
    private final Supplier<String> operatorSupplier;

    /** 无操作人供应器构造：审计操作人恒为 "unknown"。 */
    public AuditFieldListener() {
        this(null);
    }

    /**
     * 带操作人供应器构造。
     *
     * @param operatorSupplier 当前操作人标识供应器，可为 null
     */
    public AuditFieldListener(Supplier<String> operatorSupplier) {
        this.operatorSupplier = operatorSupplier;
    }

    @Override
    public void onInsert(Object entity) {
        if (entity instanceof BaseEntity baseEntity) {
            LocalDateTime now = LocalDateTime.now();
            String currentUser = getCurrentUser();

            if (baseEntity.getCreateBy() == null) {
                baseEntity.setCreateBy(currentUser);
            }
            if (baseEntity.getCreateTime() == null) {
                baseEntity.setCreateTime(now);
            }
            if (baseEntity.getUpdateBy() == null) {
                baseEntity.setUpdateBy(currentUser);
            }
            if (baseEntity.getUpdateTime() == null) {
                baseEntity.setUpdateTime(now);
            }
        }
    }

    @Override
    public void onUpdate(Object entity) {
        if (entity instanceof BaseEntity baseEntity) {
            if (baseEntity.getUpdateBy() == null) {
                baseEntity.setUpdateBy(getCurrentUser());
            }
            if (baseEntity.getUpdateTime() == null) {
                baseEntity.setUpdateTime(LocalDateTime.now());
            }
        }
    }

    /**
     * 取当前操作人标识：委托装配层注入的供应器（Web 层以当前用户上下文实现，
     * 用户名优先、用户 ID 兜底）；供应器缺失、返回空或抛错时为 "unknown"，
     * 不让审计填充失败阻断业务写入。
     *
     * @return 操作人标识，恒不为 null
     */
    private String getCurrentUser() {
        if (operatorSupplier == null) {
            return "unknown";
        }
        try {
            String operator = operatorSupplier.get();
            return operator == null || operator.isBlank() ? "unknown" : operator;
        } catch (RuntimeException e) {
            log.warn("审计操作人供应器异常，降级 unknown: {}", e.getClass().getSimpleName());
            return "unknown";
        }
    }
}
