package com.shiyu.ai.conversation.implementation.domain.chat.codec;

import com.shiyu.ai.conversation.implementation.domain.chat.model.CharacterCardV2;

import com.shiyu.ai.common.foundation.utils.JSONUtils;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

/**
 * 角色卡（CharacterCardV2）的 JSON 与 PNG 两种载体的编解码：PNG 形式把卡 JSON 写入
 * {@code chara} 关键字的 tEXt 文本块，与 SillyTavern 等工具的角色卡 PNG 互通。
 */
public final class CharacterCardCodec {
    private CharacterCardCodec() {}

    /**
     * 把角色卡序列化为 JSON 文本。
     *
     * @param card 待序列化的角色卡
     * @return 角色卡 JSON
     */
    public static String toJson(CharacterCardV2 card) {
        return JSONUtils.toJsonString(card);
    }

    /**
     * 从 JSON 文本解析角色卡。
     *
     * @param json 角色卡 JSON
     * @return 解析出的角色卡
     */
    public static CharacterCardV2 fromJson(String json) {
        return JSONUtils.parseObject(json, CharacterCardV2.class);
    }

    /**
     * 把角色卡 JSON 嵌入 PNG 的 {@code chara} tEXt 文本块并输出 PNG 字节；无封面图时
     * 用 1x1 透明图占位。
     *
     * @param card 待嵌入的角色卡
     * @param image 封面图，可为空
     * @return 内嵌角色卡数据的 PNG 字节
     * @throws IOException PNG 写入器不可用或写出失败时抛出
     */
    public static byte[] toPng(CharacterCardV2 card, BufferedImage image) throws IOException {
        BufferedImage source =
                image == null ? new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB) : image;
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("png");
        if (!writers.hasNext()) throw new IOException("PNG writer unavailable");
        ImageWriter writer = writers.next();
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                ImageOutputStream output = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(output);
            IIOMetadata metadata =
                    writer.getDefaultImageMetadata(
                            ImageTypeSpecifierAdapter.specifier(source), null);
            var root = metadata.getAsTree("javax_imageio_png_1.0");
            var text = new IIOMetadataNode("tEXt");
            var entry = new IIOMetadataNode("tEXtEntry");
            entry.setAttribute("keyword", "chara");
            entry.setAttribute("value", toJson(card));
            text.appendChild(entry);
            root.appendChild(text);
            metadata.setFromTree("javax_imageio_png_1.0", root);
            writer.write(null, new javax.imageio.IIOImage(source, null, metadata), null);
            output.flush();
            return bytes.toByteArray();
        } finally {
            writer.dispose();
        }
    }

    /**
     * 从 PNG 的 {@code chara} tEXt 文本块读出并解析角色卡。
     *
     * @param png 内嵌角色卡数据的 PNG 字节
     * @return 解析出的角色卡
     * @throws IOException PNG 读取器不可用或未找到角色卡元数据时抛出
     */
    public static CharacterCardV2 fromPng(byte[] png) throws IOException {
        try (ImageInputStream input =
                ImageIO.createImageInputStream(new ByteArrayInputStream(png))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("PNG reader unavailable");
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                IIOMetadata metadata = reader.getImageMetadata(0);
                var root = metadata.getAsTree("javax_imageio_png_1.0");
                var entries = ((org.w3c.dom.Element) root).getElementsByTagName("tEXtEntry");
                for (int i = 0; i < entries.getLength(); i++)
                    if ("chara"
                            .equals(
                                    entries.item(i)
                                            .getAttributes()
                                            .getNamedItem("keyword")
                                            .getNodeValue()))
                        return fromJson(
                                entries.item(i)
                                        .getAttributes()
                                        .getNamedItem("value")
                                        .getNodeValue());
                throw new IOException("character card metadata not found");
            } finally {
                reader.dispose();
            }
        }
    }

    /** 为封面图生成 ImageIO 写入元数据所需的类型说明符。 */
    private static final class ImageTypeSpecifierAdapter {
        static javax.imageio.ImageTypeSpecifier specifier(BufferedImage image) {
            return javax.imageio.ImageTypeSpecifier.createFromRenderedImage(image);
        }
    }
}
