package com.shiyu.ai.common.foundation.exception.file;

import com.shiyu.ai.common.foundation.exception.base.BaseException;

import java.io.Serial;

/**
 * 文件上传/处理异常，模块固定为 {@code file}，消息按国际化消息码解析。
 */
public class FileException extends BaseException {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    public FileException(String code, Object[] args) {
        super("file", code, args, null);
    }
}
