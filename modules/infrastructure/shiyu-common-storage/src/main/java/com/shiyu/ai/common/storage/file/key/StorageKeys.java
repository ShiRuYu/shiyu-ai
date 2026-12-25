package com.shiyu.ai.common.storage.file.key;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Base64;

/**
 * 存储键生成/解析工具：键形如 {namespace}{yyyy}/{MM}/{dd}/{uuid}~{原始名 Base64URL}，日期为 UTC，原始名内嵌键中以便无元数据时也能还原。
 */
public final class StorageKeys {

    private StorageKeys() {}

    /**
     * 生成唯一存储键：原始名先剥目录（空名用 unnamed）再 Base64URL 无填充编码，namespace 原样作前缀（调用方保证以 / 结尾）。
     *
     * @param namespace 命名空间前缀
     * @param originalName 原始文件名
     *
     * @return 新存储键
     */
    public static String create(String namespace, String originalName) {
        String safeName = normalizeName(originalName);
        String encodedName =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(safeName.getBytes(StandardCharsets.UTF_8));
        LocalDate date = LocalDate.now(ZoneOffset.UTC);
        return "%s%d/%02d/%02d/%s~%s"
                .formatted(
                        namespace,
                        date.getYear(),
                        date.getMonthValue(),
                        date.getDayOfMonth(),
                        Ids.hyphenated(),
                        encodedName);
    }

    /**
     * 从存储键还原原始名：取 ~ 后段 Base64URL 解码；无 ~ 或解码失败时退化为键的最后一段。
     *
     * @param key 存储键
     * @return 原始文件名或退化结果
     */
    public static String originalName(String key) {
        int separator = key.lastIndexOf('~');
        if (separator < 0 || separator == key.length() - 1) {
            return key.substring(key.lastIndexOf('/') + 1);
        }
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(key.substring(separator + 1));
            return new String(decoded, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return key.substring(key.lastIndexOf('/') + 1);
        }
    }

    private static String normalizeName(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            return "unnamed";
        }
        String normalized = originalName.replace('\\', '/');
        normalized = normalized.substring(normalized.lastIndexOf('/') + 1).trim();
        return normalized.isEmpty() ? "unnamed" : normalized;
    }
}
