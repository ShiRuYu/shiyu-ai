package com.shiyu.ai.common.storage.api;

import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import java.io.InputStream;

/**
 * 从存储读出的对象：内容流加元信息。inputStream 由调用方负责关闭，
 * size 为字节数，未知时由实现约定（可能为 -1）。
 *
 * @param inputStream 对象内容流
 * @param name 对象名称
 * @param contentType 内容类型（MIME）
 * @param size 对象字节数
 */
public record StorageObject(InputStream inputStream, String name, String contentType, long size) {}
