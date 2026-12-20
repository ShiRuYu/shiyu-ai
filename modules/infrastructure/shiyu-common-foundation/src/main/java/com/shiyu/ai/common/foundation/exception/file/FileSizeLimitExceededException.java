package com.shiyu.ai.common.foundation.exception.file;

import java.io.Serial;

/**
 * 上传文件超过大小上限时抛出，消息码 {@code upload.exceed.maxSize}，参数为允许的最大字节数。
 */
public class FileSizeLimitExceededException extends FileException {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    public FileSizeLimitExceededException(long defaultMaxSize) {
        super("upload.exceed.maxSize", new Object[] {defaultMaxSize});
    }
}
