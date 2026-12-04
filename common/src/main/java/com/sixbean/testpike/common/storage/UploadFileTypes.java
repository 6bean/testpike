package com.sixbean.testpike.common.storage;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import java.util.Locale;
import java.util.Map;


public final class UploadFileTypes {

    
    public static final long MAX_ATTACHMENT_BYTES = 10L * 1024 * 1024;

    private UploadFileTypes() {
    }

    
    public static String validateAttachment(String fileName, String declaredContentType, byte[] content) {
        return validateAttachment(UploadChannel.CHAT_IMAGE, fileName, declaredContentType, content);
    }

    /**
     * Channel-aware attachment validation against the upload catalog single
     * source. Image channels keep the strict per-format byte sniff; document
     * additions (pdf / docx / xlsx on the comment door) are verified by their
     * container signature only, because OOXML parts share one ZIP signature
     * and the comment door stores the file verbatim without parsing it.
     */
    public static String validateAttachment(UploadChannel channel, String fileName,
            String declaredContentType, byte[] content) {
        UploadFormatSpec spec = UploadFormatCatalog.spec(channel);
        boolean docCapable = spec.magicMimes().contains(UploadFormatCatalog.ZIP_MAGIC);
        if (content == null || content.length == 0) {
            throw new ServiceException("附件内容为空", BizErrorCode.VALIDATION_ERROR).withMessageKey("upload.attach.empty"); // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
        }
        if (content.length > MAX_ATTACHMENT_BYTES) {
            throw new ServiceException("附件大小超过限制（上限 10MB，当前 "
                    + (content.length / 1024 / 1024) + "MB）", BizErrorCode.VALIDATION_ERROR).withMessageKey("upload.attach.too_large", (content.length / 1024 / 1024)); // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
        }
        String lower = fileName == null ? "" : basename(fileName).toLowerCase(Locale.ROOT);
        String byExt = spec.extensionToMime().entrySet().stream()
                .filter(e -> lower.endsWith(e.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
        if (byExt == null) {
            throw new ServiceException("附件格式不支持（可选：" + spec.acceptHint() + "）",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("upload.attach.format_unsupported", spec.acceptHint());
        }
        if (isLegacyOle2(content)) {
            throw new ServiceException("「" + fileName + "」是旧版 Office 格式（.doc/.xls/.ppt），"
                    + "不被接受；请在评论输入框的附件入口改传另存为 .docx/.xlsx 的文件",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("upload.attach.legacy_office", fileName);
        }
        String magic = detectMagic(content, docCapable);
        if (magic == null) {
            throw new ServiceException("「" + fileName + "」不是有效的"
                    + (docCapable ? "图片/文档" : "图片") + "文件（文件内容与扩展名不符）",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("upload.attach.content_mismatch", fileName);
        }
        boolean matches = magic.equals(byExt)
                || (UploadFormatCatalog.ZIP_MAGIC.equals(magic)
                        && byExt.startsWith("application/vnd.openxmlformats"));
        if (!matches) {
            throw new ServiceException("附件扩展名与实际"
                    + (docCapable ? "文件" : "图片") + "格式不符（拒绝伪装文件）",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("upload.attach.extension_mismatch");
        }
        String declared = normalizeDeclared(declaredContentType);
        boolean declaredOk = declared.isEmpty() || magic.equals(declared)
                // Browsers routinely stamp opaque MIME on drag-dropped files;
                // for container-checked documents any application/* label is
                // informational, the byte sniff is authoritative.
                || (docCapable && declared.equals("application/octet-stream"))
                || (docCapable && UploadFormatCatalog.ZIP_MAGIC.equals(magic)
                        && declared.startsWith("application/"));
        if (!declaredOk) {
            throw new ServiceException("附件声明格式与实际内容不符（拒绝伪装文件）",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("upload.attach.declared_mismatch");
        }
        return magic.equals(UploadFormatCatalog.ZIP_MAGIC) ? byExt : magic;
    }

    
    /** OLE2 compound file (legacy .doc/.xls/.ppt) — refused with save-as guidance. */
    private static boolean isLegacyOle2(byte[] b) {
        return b.length >= 4 && (b[0] & 0xFF) == 0xD0 && (b[1] & 0xFF) == 0xCF
                && (b[2] & 0xFF) == 0x11 && (b[3] & 0xFF) == 0xE0;
    }

    /**
     * Byte sniff. Container signatures (ZIP for OOXML, PDF) are only
     * reported for channels whose catalog row declares them, so image doors
     * keep refusing zip/pdf payloads with the legacy wording path.
     */
    private static String detectMagic(byte[] b, boolean containerAware) {
        if (containerAware) {
            if (b.length >= 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F') {
                return "application/pdf";
            }
            if (b.length >= 4 && b[0] == 'P' && b[1] == 'K' && b[2] == 0x03 && b[3] == 0x04) {
                return UploadFormatCatalog.ZIP_MAGIC;
            }
        }
        if (b.length >= 4 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return "image/png";
        }
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (b.length >= 4 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') {
            return "image/gif";
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "image/webp";
        }
        return null;
    }

    
    private static String normalizeDeclared(String declared) {
        if (declared == null) {
            return "";
        }
        int semicolon = declared.indexOf(';');
        String v = semicolon >= 0 ? declared.substring(0, semicolon) : declared;
        return v.trim().toLowerCase(Locale.ROOT);
    }

    
    private static String basename(String fileName) {
        int slash = Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\'));
        return slash >= 0 ? fileName.substring(slash + 1) : fileName;
    }
}
