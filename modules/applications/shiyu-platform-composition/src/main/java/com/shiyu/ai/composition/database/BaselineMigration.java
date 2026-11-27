package com.shiyu.ai.composition.database;

import java.util.List;

/**
 * 一次基线版本升级：把数据库从 {@code targetVersion - 1} 升到 {@code targetVersion}。
 *
 * @param targetVersion 升级后的基线版本号
 * @param description 升级内容说明
 * @param updates 本次升级要按顺序执行的增补脚本
 */
record BaselineMigration(int targetVersion, String description, List<BaselineUpdate> updates) {}
