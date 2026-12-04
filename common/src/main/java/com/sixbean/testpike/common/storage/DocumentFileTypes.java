package com.sixbean.testpike.common.storage;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Single source of the document-chain file-type rules: the extension whitelist,
 * the display-name stripping, the storage suffix / content-type mapping, and the
 * bare-token gate that external facades (the MCP upload tool preflight) reuse so
 * the advertised format set can never drift from what the chain accepts.
 * The chain accepts pdf, docx / xlsx / pptx, markdown, txt, csv (rendered as
 * a GFM table by the shared csv extractor), and the image family
 * (png / jpg / webp / gif / bmp — images are transcribed asynchronously through
 * the parse chain instead of being text-extracted at upload). Legacy OLE2 office
 * extensions are refused with the save-as guidance instead of a bare
 * "unsupported". New package formats join this map together with their extractor
 * component — never as a loose literal at a call site (R40).
 */
public final class DocumentFileTypes {

    public static final String TYPE_PDF = "pdf";
    public static final String TYPE_MARKDOWN = "markdown";
    public static final String TYPE_DOCX = "docx";
    public static final String TYPE_XLSX = "xlsx";
    public static final String TYPE_PPTX = "pptx";
    public static final String TYPE_TXT = "txt";
    public static final String TYPE_CSV = "csv";
    public static final String TYPE_PNG = "png";
    public static final String TYPE_JPEG = "jpg";
    public static final String TYPE_WEBP = "webp";
    public static final String TYPE_GIF = "gif";
    public static final String TYPE_BMP = "bmp";

    /** Image types go through the async transcription chain, not text extractors. */
    private static final Set<String> IMAGE_TYPES = Set.of(
            TYPE_PNG, TYPE_JPEG, TYPE_WEBP, TYPE_GIF, TYPE_BMP);

    private static final Map<String, String> EXT_TO_TYPE = new LinkedHashMap<>();
    private static final Map<String, String> TYPE_TO_SUFFIX = new LinkedHashMap<>();
    private static final Map<String, String> TYPE_TO_CONTENT_TYPE = new LinkedHashMap<>();
    private static final Map<String, String> LEGACY_TO_TARGET = new LinkedHashMap<>();

    static {
        EXT_TO_TYPE.put("pdf", TYPE_PDF);
        EXT_TO_TYPE.put("md", TYPE_MARKDOWN);
        EXT_TO_TYPE.put("markdown", TYPE_MARKDOWN);
        EXT_TO_TYPE.put("docx", TYPE_DOCX);
        EXT_TO_TYPE.put("xlsx", TYPE_XLSX);
        EXT_TO_TYPE.put("pptx", TYPE_PPTX);
        EXT_TO_TYPE.put("txt", TYPE_TXT);
        EXT_TO_TYPE.put("csv", TYPE_CSV);
        EXT_TO_TYPE.put("png", TYPE_PNG);
        EXT_TO_TYPE.put("jpg", TYPE_JPEG);
        EXT_TO_TYPE.put("jpeg", TYPE_JPEG);
        EXT_TO_TYPE.put("webp", TYPE_WEBP);
        EXT_TO_TYPE.put("gif", TYPE_GIF);
        EXT_TO_TYPE.put("bmp", TYPE_BMP);

        TYPE_TO_SUFFIX.put(TYPE_PDF, ".pdf");
        TYPE_TO_SUFFIX.put(TYPE_MARKDOWN, ".md");
        TYPE_TO_SUFFIX.put(TYPE_DOCX, ".docx");
        TYPE_TO_SUFFIX.put(TYPE_XLSX, ".xlsx");
        TYPE_TO_SUFFIX.put(TYPE_PPTX, ".pptx");
        TYPE_TO_SUFFIX.put(TYPE_TXT, ".txt");
        TYPE_TO_SUFFIX.put(TYPE_CSV, ".csv");
        TYPE_TO_SUFFIX.put(TYPE_PNG, ".png");
        TYPE_TO_SUFFIX.put(TYPE_JPEG, ".jpg");
        TYPE_TO_SUFFIX.put(TYPE_WEBP, ".webp");
        TYPE_TO_SUFFIX.put(TYPE_GIF, ".gif");
        TYPE_TO_SUFFIX.put(TYPE_BMP, ".bmp");

        TYPE_TO_CONTENT_TYPE.put(TYPE_PDF, "application/pdf");
        TYPE_TO_CONTENT_TYPE.put(TYPE_MARKDOWN, "text/markdown");
        TYPE_TO_CONTENT_TYPE.put(TYPE_DOCX, "application/vnd.openxmlformats-officedocument"
                + ".wordprocessingml.document");
        TYPE_TO_CONTENT_TYPE.put(TYPE_XLSX, "application/vnd.openxmlformats-officedocument"
                + ".spreadsheetml.sheet");
        TYPE_TO_CONTENT_TYPE.put(TYPE_PPTX, "application/vnd.openxmlformats-officedocument"
                + ".presentationml.presentation");
        TYPE_TO_CONTENT_TYPE.put(TYPE_TXT, "text/plain");
        TYPE_TO_CONTENT_TYPE.put(TYPE_CSV, "text/csv");
        TYPE_TO_CONTENT_TYPE.put(TYPE_PNG, "image/png");
        TYPE_TO_CONTENT_TYPE.put(TYPE_JPEG, "image/jpeg");
        TYPE_TO_CONTENT_TYPE.put(TYPE_WEBP, "image/webp");
        TYPE_TO_CONTENT_TYPE.put(TYPE_GIF, "image/gif");
        TYPE_TO_CONTENT_TYPE.put(TYPE_BMP, "image/bmp");

        LEGACY_TO_TARGET.put("doc", "docx");
        LEGACY_TO_TARGET.put("xls", "xlsx");
        LEGACY_TO_TARGET.put("ppt", "pptx");
    }

    private DocumentFileTypes() {
    }

    /** Canonical type for a filename; throws a refusal naming the extension. */
    public static String resolve(String filename) {
        String lower = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        if (dot < 0 || dot == lower.length() - 1) {
            throw new ServiceException("不支持的文件类型，仅支持 pdf / markdown（.md/.markdown）" // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                    + "/ txt / csv / docx / xlsx / pptx / 图片（png / jpg / webp / gif / bmp），" // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                    + "请重新选择文件上传，" // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                    + "正确写法示例：需求说明.md / spec.pdf / 设计说明.docx / 数据字典.xlsx / 参数表.csv / 界面截图.png", // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("document.format.type_missing");
        }
        String ext = lower.substring(dot + 1);
        String type = EXT_TO_TYPE.get(ext);
        if (type != null) {
            return type;
        }
        if (LEGACY_TO_TARGET.containsKey(ext)) {
            throw legacyRefusal(ext);
        }
        throw new ServiceException("不支持的文件类型 ." + ext + "，仅支持 pdf / markdown（.md/.markdown）" // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                + "/ txt / csv / docx / xlsx / pptx / 图片（png / jpg / webp / gif / bmp），请改名或转存后重新上传，" // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                + "正确写法示例：spec.pdf / 需求说明.md / 设计说明.docx / 数据字典.xlsx / 参数表.csv / 界面截图.png", // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("document.format.type_unsupported", ext);
    }

    /**
     * Gate for facade callers that hold a bare extension or doc_type token
     * instead of a filename (the MCP upload preflight). Same accept set and
     * same refusal wording family as {@link #resolve(String)} — the second
     * consumer references this class rather than copying the whitelist (R40).
     */
    public static void requireSupported(String extensionOrType) {
        String token = extensionOrType == null ? ""
                : String.valueOf(extensionOrType).trim().toLowerCase(Locale.ROOT);
        if (token.startsWith(".")) {
            token = token.substring(1);
        }
        if (EXT_TO_TYPE.containsKey(token)) {
            return;
        }
        if (LEGACY_TO_TARGET.containsKey(token)) {
            throw legacyRefusal(token);
        }
        throw new ServiceException("暂仅支持 pdf / markdown（.md/.markdown）/ txt / csv / docx / xlsx / pptx" // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                + " / 图片（png / jpg / webp / gif / bmp）文档" // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                + "（当前格式: " + (token.isEmpty() ? "未识别扩展名" : token) // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                + "），请转换格式后重新提交",
                BizErrorCode.VALIDATION_ERROR)
                .withMessageKey(token.isEmpty() ? "document.format.type_token_missing"
                        : "document.format.type_token_unsupported", token);
    }

    /** Accepted type values of the document chain (contract assertions read this, never a copy). */
    public static Set<String> supportedTypes() {
        return new LinkedHashSet<>(EXT_TO_TYPE.values());
    }

    /**
     * Every accepted extension token including display aliases (dot-free),
     * so the upload format registry can derive its DOC_CHAIN row without a
     * second copy of the whitelist.
     */
    public static Set<String> acceptedExtensionTokens() {
        return new LinkedHashSet<>(EXT_TO_TYPE.keySet());
    }

    /** True when the type is an image family member (async transcription route). */
    public static boolean isImage(String fileType) {
        return fileType != null && IMAGE_TYPES.contains(fileType);
    }

    /** Storage content type of an accepted type (data-url mime for provider inlining). */
    public static String contentTypeOf(String fileType) {
        String mime = TYPE_TO_CONTENT_TYPE.get(fileType);
        return mime == null ? "application/octet-stream" : mime;
    }

    private static ServiceException legacyRefusal(String ext) {
        return new ServiceException("老格式 ." + ext + "（Office 97-2003 复合文档）不支持，" // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                + "请在 Office 中另存为 ." + LEGACY_TO_TARGET.get(ext) + " 后重新上传，" // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                + "入口=「需求提取」页「上传文档」按钮", // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("document.format.type_legacy", ext, LEGACY_TO_TARGET.get(ext));
    }

    /** Display name without the extension (lineage matching key). */
    public static String stripExtension(String filename) {
        int dot = filename == null ? -1 : filename.lastIndexOf('.');
        return dot <= 0 ? filename : filename.substring(0, dot);
    }

    public static String storageSuffix(String fileType) {
        return TYPE_TO_SUFFIX.getOrDefault(fileType, ".md");
    }

    public static String contentType(String fileType) {
        return TYPE_TO_CONTENT_TYPE.getOrDefault(fileType, "text/markdown");
    }
}
