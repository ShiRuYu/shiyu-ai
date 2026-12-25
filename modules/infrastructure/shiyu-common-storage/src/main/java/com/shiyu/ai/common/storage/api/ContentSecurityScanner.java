package com.shiyu.ai.common.storage.api;

import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import java.io.IOException;
import java.io.InputStream;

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

    /**
     * 流式校验：语义同 {@link #validate(String, String, byte[])}，但不要求调用方把整文件读入内存。
     * 实现可只读文件头（魔数）或流式扫全流（如 docx 的 zip 结构），读多少由实现决定，
     * 调用方不得假设流被读完或仍可从头读——落盘时应重新打开流。
     *
     * <p>默认实现读全流再委托字节版，仅为兼容既有实现；处理大文件的实现应覆写为真流式。
     *
     * @param fileName 原始文件名，用于扩展名白名单判定
     * @param contentType 客户端声明的 MIME 类型，口径同字节版
     * @param input 内容流，调用方负责关闭；为 null 时按空内容处理
     * @param size 内容实际字节数，须与流的真实长度一致（大小上限与膨胀比判定以此为准）
     * @throws IOException 读取内容流失败
     */
    default void validate(String fileName, String contentType, InputStream input, long size)
            throws IOException {
        validate(fileName, contentType, input == null ? null : input.readAllBytes());
    }
}
