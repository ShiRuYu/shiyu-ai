package com.shiyu.ai.common.storage.api;

import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import java.time.Instant;

/**
 * 已存文件的元信息视图：列举与详情查询返回，不含内容本身。
 *
 * @param key 存储键，读写删除都以它定位
 * @param name 文件名
 * @param size 字节数
 * @param contentType 内容类型（MIME）
 * @param lastModified 最后修改时间
 * @param url 访问地址，无直链的存储实现可空
 * @param storageType 存储实现类型，如 local、s3
 */
public record StoredFile(
        String key,
        String name,
        long size,
        String contentType,
        Instant lastModified,
        String url,
        String storageType) {}
