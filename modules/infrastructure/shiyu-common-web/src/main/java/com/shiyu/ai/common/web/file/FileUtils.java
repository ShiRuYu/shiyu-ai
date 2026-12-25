package com.shiyu.ai.common.web.file;

import com.shiyu.ai.common.foundation.utils.Ids;

import cn.hutool.core.io.FileUtil;

import com.shiyu.ai.common.foundation.utils.StringUtils;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * 文件上传/下载的 Web 侧辅助：附件下载响应头、文件名百分号编码、上传扩展名校验，
 * 以及生成随机文件名的安全落盘路径；通用文件操作继承自 Hutool {@link FileUtil}。
 */
public class FileUtils extends FileUtil {

    /** 文件名与扩展名之间的分隔符。 */
    private static final String FILE_EXTENTION_SPLIT = ".";

    /**
     * 下载文件名重新编码
     *
     * @param response 响应对象
     * @param realFileName 真实文件名
     */
    public static void setAttachmentResponseHeader(
            HttpServletResponse response, String realFileName) {
        String percentEncodedFileName = percentEncode(realFileName);
        String contentDispositionValue =
                "attachment; filename=%s;filename*=utf-8''%s"
                        .formatted(percentEncodedFileName, percentEncodedFileName);
        response.addHeader(
                "Access-Control-Expose-Headers", "Content-Disposition,download-filename");
        response.setHeader("Content-disposition", contentDispositionValue);
        response.setHeader("download-filename", percentEncodedFileName);
    }

    /**
     * 百分号编码工具方法
     *
     * @param s 需要百分号编码的字符串
     * @return 百分号编码后的字符串
     */
    public static String percentEncode(String s) {
        String encode = URLEncoder.encode(s, StandardCharsets.UTF_8);
        return encode.replaceAll("\\+", "%20");
    }

    /**
     * 按扩展名校验上传文件：取原始文件名最后一个 {@code .} 之后的后缀转小写后，
     * 与允许列表逐一比对（列表元素须为小写、不带点）。只看文件名，不校验文件内容。
     *
     * @param file 上传文件；为 {@code null} 或空文件直接判定不通过
     * @param ALLOWED_EXTENSIONS 允许的扩展名（小写、不带点），如 {@code {"png", "jpg"}}
     * @return 后缀在允许列表中时为 {@code true}；文件名为空或无后缀时为 {@code false}
     */
    public static boolean isValidFileExtention(MultipartFile file, String[] ALLOWED_EXTENSIONS) {
        if (file == null || file.isEmpty()) {
            return false;
        }
        final String filename = file.getOriginalFilename();
        if (StringUtils.isBlank(filename) || !filename.contains(FILE_EXTENTION_SPLIT)) {
            return false;
        }
        // 获取文件后缀
        String fileExtension = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase();

        return Arrays.asList(ALLOWED_EXTENSIONS).contains(fileExtension);
    }

    /**
     * 获取安全的文件路径
     *
     * @param originalFilename 原始文件名
     * @param secureFilePath 安全路径
     * @return 安全文件路径
     */
    public static String getSecureFilePathForUpload(
            final String originalFilename, final String secureFilePath) {
        String extension =
                originalFilename.substring(originalFilename.lastIndexOf(FILE_EXTENTION_SPLIT));
        String newFileName = Ids.hyphenated() + extension;

        return secureFilePath + newFileName; // 预定义安全路径
    }
}
