package com.sixbean.testpike.common.storage;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Single source of the upload format registry (R40): one entry per
 * {@link UploadChannel} declaring the accepted extension set, the
 * extension-to-mime table, the magic-byte mime families the runtime validator
 * checks, and the anchors where the size limit and refusal wording live.
 * Runtime validators (UploadFileTypes for the image attachment family,
 * DocumentFileTypes for the document chain) and the static endpoint census
 * gate (tools/upload_channel_gate.py) both consume this registry, so a format
 * can never differ between what an endpoint advertises and what it accepts.
 * Anchors are class/member references kept honest against the code — new
 * channels start here, never as a loose literal at a call site.
 */
public final class UploadFormatCatalog {

    /** Image attachment family shared by the chat and comment channels. */
    private static final Map<String, String> IMAGE_EXT_MIME = ordered(
            ".png", "image/png",
            ".jpg", "image/jpeg",
            ".jpeg", "image/jpeg",
            ".gif", "image/gif",
            ".webp", "image/webp");

    private static final Set<String> IMAGE_MAGICS = Set.of(
            "image/png", "image/jpeg", "image/gif", "image/webp");

    private static final String IMAGE_HINT = ".png / .jpg/.jpeg / .gif / .webp";

    // Comment attachment door extension : documents are stored and
    // downloaded verbatim (never parsed here), so the door only needs a
    // container sniff. OOXML (docx/xlsx) share the ZIP container signature,
    // so both map onto ZIP_MAGIC below instead of distinct byte families.
    public static final String ZIP_MAGIC = "container/zip";
    private static final String PDF_MAGIC = "application/pdf";
    private static final String DOCX_MIME =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final String XLSX_MIME =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private static final String GATEWAY_SIZE_ANCHOR =
            "gateway:spring.servlet.multipart.max-file-size";

    private static final Map<UploadChannel, UploadFormatSpec> SPECS = build();

    private UploadFormatCatalog() {
    }

    /** Format contract of a registered channel (never null). */
    public static UploadFormatSpec spec(UploadChannel channel) {
        UploadFormatSpec spec = SPECS.get(channel);
        if (spec == null) {
            throw new IllegalStateException("Upload channel without a catalog entry: " + channel);
        }
        return spec;
    }

    public static Set<UploadChannel> channels() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(SPECS.keySet()));
    }

    private static Map<UploadChannel, UploadFormatSpec> build() {
        Map<UploadChannel, UploadFormatSpec> m = new EnumMap<>(UploadChannel.class);
        m.put(UploadChannel.DOC_CHAIN, imageless(UploadChannel.DOC_CHAIN,
                docChainExtensions(), GATEWAY_SIZE_ANCHOR,
                "common:DocumentFileTypes.requireSupported"));
        m.put(UploadChannel.IMPORT_CASES, imageless(UploadChannel.IMPORT_CASES,
                Set.of(".xlsx"), GATEWAY_SIZE_ANCHOR,
                "core:import domain refusal wording"));
        m.put(UploadChannel.IMPORT_REQUIREMENTS, imageless(UploadChannel.IMPORT_REQUIREMENTS,
                Set.of(".xlsx"), GATEWAY_SIZE_ANCHOR,
                "core:import domain refusal wording"));
        m.put(UploadChannel.USER_IMPORT, imageless(UploadChannel.USER_IMPORT,
                Set.of(".xlsx", ".csv"), GATEWAY_SIZE_ANCHOR,
                "core:user domain refusal wording"));
        m.put(UploadChannel.CHAT_IMAGE, image(UploadChannel.CHAT_IMAGE,
                "common:UploadFileTypes.MAX_ATTACHMENT_BYTES (10MB)"));
        // Chat document door : same extension family as the
        // document chain (derived, not copied) and the same gateway size
        // anchor; refusal wording lives at the core service door.
        m.put(UploadChannel.CHAT_DOC, imageless(UploadChannel.CHAT_DOC,
                docChainExtensions(), GATEWAY_SIZE_ANCHOR,
                "core:ChatDocServiceImpl refusal wording"));
        // Comment attachment door : images plus stored-verbatim documents
        // (pdf/docx/xlsx). No parsing at this door; the container sniff below
        // shares the catalog single source.
        m.put(UploadChannel.COMMENT_ATTACHMENT, imagePlusDocs(UploadChannel.COMMENT_ATTACHMENT,
                ordered(".pdf", PDF_MAGIC, ".docx", DOCX_MIME, ".xlsx", XLSX_MIME),
                Set.of(PDF_MAGIC, ZIP_MAGIC),
                ".pdf / .docx / .xlsx"));
        // Spec-import door: machine-readable contracts only. The wizard file
        // slot additionally offers the document family (.md/.txt/.docx/.pdf);
        // those detour to the DOCUMENT channel as category TEST_SPEC and ride
        // the AI extraction path, so they never reach this endpoint.
        m.put(UploadChannel.SPEC_IMPORT, imageless(UploadChannel.SPEC_IMPORT,
                Set.of(".json", ".yaml", ".yml", ".txt"),
                "core:ApiSpecServiceImpl.MAX_BYTES (5MB)",
                "core:ApiSpecServiceImpl refusal wording"));
        m.put(UploadChannel.MOCK_STUB, imageless(UploadChannel.MOCK_STUB,
                Set.of(".json", ".yaml", ".yml"),
                "browser-side reader (no server multipart endpoint)",
                "frontend:MockStubDirectWizard refusal wording"));
        m.put(UploadChannel.SKILL_MARKET, imageless(UploadChannel.SKILL_MARKET,
                Set.of(".md", ".zip"), GATEWAY_SIZE_ANCHOR,
                "core:SkillPackSupport refusal wording"));
        m.put(UploadChannel.TOOL_MARKET, imageless(UploadChannel.TOOL_MARKET,
                Set.of(".json", ".zip"),
                "core:ToolPackSupport.CONTRACT_MAX_BYTES (1MB)",
                "core:ToolPackSupport refusal wording"));
        m.put(UploadChannel.PLUGIN_REGISTRY, imageless(UploadChannel.PLUGIN_REGISTRY,
                Set.of(".yaml", ".yml"),
                "core:PluginDescriptorSupport.MAX_BYTES (64KB)",
                "core:PluginDescriptorSupport refusal wording"));
        m.put(UploadChannel.APP_PACKAGE, imageless(UploadChannel.APP_PACKAGE,
                Set.of(".apk", ".hap", ".ipa", ".zip"), GATEWAY_SIZE_ANCHOR,
                "core:appauto domain refusal wording"));
        m.put(UploadChannel.PERF_DATASET, imageless(UploadChannel.PERF_DATASET,
                Set.of(".csv", ".xlsx"), GATEWAY_SIZE_ANCHOR,
                "core:PerfCsvParser refusal wording"));
        if (m.size() != UploadChannel.values().length) {
            throw new IllegalStateException("UploadFormatCatalog covers " + m.size()
                    + " channels but the enum declares " + UploadChannel.values().length);
        }
        return Collections.unmodifiableMap(m);
    }

    private static UploadFormatSpec imageless(UploadChannel channel, Set<String> extensions,
            String sizeAnchor, String messageAnchor) {
        return new UploadFormatSpec(channel, extensions, Map.of(), Set.of(),
                sizeAnchor, messageAnchor, "");
    }

    private static UploadFormatSpec image(UploadChannel channel, String sizeAnchor) {
        return new UploadFormatSpec(channel,
                new LinkedHashSet<>(IMAGE_EXT_MIME.keySet()), IMAGE_EXT_MIME,
                IMAGE_MAGICS, sizeAnchor,
                "common:UploadFileTypes.validateAttachment", IMAGE_HINT);
    }

    /** Image family plus stored-verbatim document types for one channel. */
    private static UploadFormatSpec imagePlusDocs(UploadChannel channel,
            Map<String, String> docExtMime, Set<String> docMagics, String docHint) {
        Set<String> exts = new LinkedHashSet<>(IMAGE_EXT_MIME.keySet());
        exts.addAll(docExtMime.keySet());
        Map<String, String> merged = new LinkedHashMap<>(IMAGE_EXT_MIME);
        merged.putAll(docExtMime);
        Set<String> magics = new LinkedHashSet<>(IMAGE_MAGICS);
        magics.addAll(docMagics);
        return new UploadFormatSpec(channel, exts, merged, Set.copyOf(magics),
                "common:UploadFileTypes.MAX_ATTACHMENT_BYTES (10MB)",
                "common:UploadFileTypes.validateAttachment",
                IMAGE_HINT + " / " + docHint);
    }

    /** Document-chain extensions derived from the chain single source (no copy). */
    private static Set<String> docChainExtensions() {
        Set<String> out = new LinkedHashSet<>();
        for (String token : DocumentFileTypes.acceptedExtensionTokens()) {
            out.add("." + token);
        }
        return out;
    }

    private static Map<String, String> ordered(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return Collections.unmodifiableMap(m);
    }

    /** Channels whose runtime validation performs magic-byte sniffing. */
    public static List<UploadChannel> magicCheckedChannels() {
        return List.of(UploadChannel.CHAT_IMAGE, UploadChannel.COMMENT_ATTACHMENT);
    }
}
