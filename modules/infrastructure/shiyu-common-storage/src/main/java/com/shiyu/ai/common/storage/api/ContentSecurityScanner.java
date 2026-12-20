package com.shiyu.ai.common.storage.api;

import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

/**
 * 上传内容安全扫描契约：文件落盘前校验文件名、声明类型与实际字节是否一致且不含危险内容，不通过时抛异常阻断上传。
 */
public interface ContentSecurityScanner {

    /**
     * 校验待上传文件内容，校验不通过抛运行时异常，调用方不得继续落盘。
     *
     * @param fileName 原始文件名，用于扩展名白名单判定
     *
     * @param contentType 客户端声明的 MIME 类型，须与扩展名推断类型相符（可带 charset 参数）；
     *     空声明或 application/octet-stream 视为未声明具体类型，以扩展名与文件头检查为准
     * @param content 文件全部字节，用于魔数与恶意特征检查
     */
    void validate(String fileName, String contentType, byte[] content);
}
