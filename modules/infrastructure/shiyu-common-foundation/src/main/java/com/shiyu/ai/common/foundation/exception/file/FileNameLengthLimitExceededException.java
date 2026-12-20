package com.shiyu.ai.common.foundation.exception.file;

import java.io.Serial;

/**
 * 上传文件名超过长度上限时抛出，消息码 {@code upload.filename.exceed.length}，
 * 参数为允许的最大文件名长度。
 */
public class FileNameLengthLimitExceededException extends FileException {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    public FileNameLengthLimitExceededException(int defaultFileNameLength) {
        super("upload.filename.exceed.length", new Object[] {defaultFileNameLength});
    }
}
