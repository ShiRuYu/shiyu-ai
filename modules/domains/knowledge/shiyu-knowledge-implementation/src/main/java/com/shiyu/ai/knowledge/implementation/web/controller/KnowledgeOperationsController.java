package com.shiyu.ai.knowledge.implementation.web.controller;

import com.shiyu.ai.knowledge.implementation.web.api.KnowledgeApiVersion;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 嵌入式存储运维端点（/api/knowledge/system）：运行状态、整包备份与备份可恢复性校验。
 * 状态与校验要求 knowledge:list，触发备份要求 knowledge:edit。
 */
@RestController
@RequestMapping("/api/knowledge/system")
@RequiredArgsConstructor
@Tag(name = "知识引擎运维")
public class KnowledgeOperationsController {

    /**
     * 嵌入式 H2 与文件目录的备份、恢复校验服务。
     */
    private final EmbeddedBackupService backupService;

    /**
     * 读取嵌入式存储状态：数据目录、磁盘可用/总容量、单写者标记与数据库类型。
     *
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 状态键值表（dataRoot、usableBytes、totalBytes、singleWriter、database）
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping("/status")
    public Result<Map<String, Object>> status(
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(backupService.status());
    }

    /**
     * 立即生成一份整包备份：将 H2 数据库备份与 files/models/index 目录打包为带 manifest 的 zip。
     *
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 备份结果，含备份文件名与大小等信息
     */
    @SaCheckPermission("knowledge:edit")
    @PostMapping("/backup")
    public Result<EmbeddedBackupService.BackupResult> backup(
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(backupService.backup());
    }

    /**
     * 校验备份包可恢复性：仅接受备份目录内的纯文件名，检查 zip 中数据库备份与 manifest 是否齐全，不实际恢复。
     *
     * @param fileName 备份文件名，不得含路径
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 校验结果，含是否有效、zip 条目数与错误列表
     */
    @SaCheckPermission("knowledge:list")
    @PostMapping("/restore-check")
    public Result<EmbeddedBackupService.RestoreCheckResult> restoreCheck(
            @RequestParam String fileName,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(backupService.restoreCheck(fileName));
    }
}
