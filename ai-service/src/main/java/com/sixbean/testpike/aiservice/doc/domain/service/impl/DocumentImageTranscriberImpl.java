package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.aichat.domain.component.FailureScreenshotBytesFetcher;
import com.sixbean.testpike.aiservice.doc.api.dto.ImageTranscribeOutcome;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputParser;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionParseResult;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionSummaryRenderer;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionSummaryCapResult;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionSummarySectionCapper;
import com.sixbean.testpike.aiservice.doc.domain.service.DocumentImageTranscriber;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;
import com.sixbean.testpike.aiservice.ocr.api.dto.OcrArchiveResult;
import com.sixbean.testpike.aiservice.ocr.api.dto.OcrFallbackOutcome;
import com.sixbean.testpike.aiservice.ocr.domain.service.OcrTextFallbackReader;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionMaterialArchive;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionPromptFamilyReader;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunRecorder;
import com.sixbean.testpike.common.storage.DocumentFileTypes;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.List;

/**
 * Two-level image-document transcription.
 * <p>Routing: the primary leg asks the configured vision model for a
 * VERBATIM markdown transcription — its own contract prompt, deliberately
 * separate from the chat 600-character description channel (the dialog
 * resolver observes, this worker transcribes; reusing that prompt would drop
 * everything below the summary). When vision is switched off or unconfigured,
 * or the vision leg itself fails, the fallback leg routes the same bytes
 * through the shared {@link OcrTextFallbackReader} (OCR engine + grid
 * assembler, {@code <ocr_derived>} provenance single source). A sparse or
 * dead OCR round produces an honest refusal naming both legs and the settings
 * keys — never a silent empty document.
 * <p>All thresholds are hot-tunable sys config: {@code ai.doc.image.max-mb},
 * {@code ai.doc.image.downscale-max-px}, {@code ai.doc.image.transcribe-max-chars},
 * {@code ai.ocr.fallback-line-min}. Oversized pixels are downscaled before
 * crossing to the provider (bytes never leave the box larger than the cap).
 */
@Service
public class DocumentImageTranscriberImpl implements DocumentImageTranscriber {

    /** Audit function label of the transcription leg (usage pages show this). */
    static final String FUNCTION_NAME = "图片文档转录";

    /**
     * Verbatim-transcription contract — see the class header for why it is its
     * own prompt. The answer is the structured form the parser validates;
     * {@link VisionSummaryRenderer} turns it back into the markdown the chunk
     * chain consumes, so the prompt and the pipe share one shape.
     */
    static final String TRANSCRIBE_RULES =
            "你是文档图片转录员，服务测试资产提取链。对这张图片执行逐字转录，只输出一个 JSON 对象"
                    + "（不要代码围栏、不要解释、不要前言或总结），结构如下："
                    + "{\"schema\":\"vision.verbatim-transcript/v1\",\"sections\":["
                    + "{\"key\":\"body\",\"title\":\"逐字转录\",\"lines\":[\"第一行原文\",\"第二行原文\"]}]}；"
                    + "要求：①sections 必须含 key 为 \"body\" 的一节（多页文档可按页附加节，key 自拟，body 节仍保留）；"
                    + "②lines 为字符串数组，按视觉阅读顺序（从上到下、从左到右）逐行给出，每元素一行原文，"
                    + "保持原语言，不改写、不概括、不翻译、不省略任何可见文字；"
                    + "③标题行以 # 开头、表格按 GFM 行给出（表头分隔行必写，单元格内换行用 <br>），均作为独立 lines 元素；"
                    + "④模糊不可辨的字符用【不可辨】占位，严禁编造。";

    /** Audit function label of the embedded-prototype summary leg. */
    static final String ASSET_FUNCTION_NAME = "原型图语义摘要";

    /**
     * Structured-summary contract for embedded prototype pictures. A figure
     * bundle inside a hundred-thousand-word spec is read for its PAGE
     * STRUCTURE (page name / navigation / field list / actions / validation
     * hints) plus, verbatim, the identifier-prefixed requirement annotation
     * lines drawn on the mockup: those notes are often the only carrier of a
     * requirement, so paraphrasing them drops the fact for good. Verbatim
     * transcription of 80 whole mockups would still flood the extraction
     * budget, hence the ban stays scoped to everything but that section.
     * Deliberately separate from {@link #TRANSCRIBE_RULES}.
     */
    static final String PROTOTYPE_SUMMARY_RULES =
            "你是界面原型图分析员，服务测试需求提取链。这张图片是一个软件界面原型稿。"
                    + "只输出一个 JSON 对象（不要代码围栏、不要解释、不要前言），结构如下："
                    + "{\"schema\":\"vision.prototype-summary/v1\",\"sections\":["
                    + "{\"key\":\"page\",\"title\":\"页面名\",\"lines\":[]},"
                    + "{\"key\":\"navigation\",\"title\":\"导航\",\"lines\":[]},"
                    + "{\"key\":\"fields\",\"title\":\"字段清单\",\"lines\":[]},"
                    + "{\"key\":\"actions\",\"title\":\"操作\",\"lines\":[]},"
                    + "{\"key\":\"validation\",\"title\":\"校验提示\",\"lines\":[]},"
                    + "{\"key\":\"annotations\",\"title\":\"需求标注\",\"lines\":[]}]}；"
                    + "六节全部给出、顺序不变、lines 均为字符串数组，画面上没有的节 lines 写 [\"无\"]："
                    + "①page=标题、面包屑或导航高亮指示的页面名称；"
                    + "②navigation=可见的菜单、页签、按钮组及其指向；"
                    + "③fields=输入框、下拉、开关等表单项逐条列出（标签名、可见占位或默认值、必填标记）；"
                    + "④actions=提交、查询、导入、删除等可执行动作；"
                    + "⑤validation=画面上出现的校验文案、提示气泡、红字错误；"
                    + "⑥annotations=画面上以编号开头的需求或规则说明行（例如 REQ-I01：……）逐条原样转录，"
                    + "编号、标点与正文一字不改，不得概括、合并或省略其中任何一条，每行一个 lines 元素。"
                    + "只描述画面可见内容，模糊处用【不可辨】占位，严禁编造；"
                    + "除⑥需求标注（key=annotations）的编号说明行外，不要逐字转录整页文字。";

    /** Operator-visible reason when the vision leg answers nothing; the OCR leg takes over. */
    static final String EMPTY_TRANSCRIPT_REASON = "视觉模型未返回任何转录内容"; // no-cjk-keep: operator-visible message, keying tracked with the surface i18n batch

    /** Operator-visible reason when the summary leg answers nothing; no OCR stand-in for structure. */
    static final String EMPTY_SUMMARY_REASON = "视觉模型未返回任何摘要内容"; // no-cjk-keep: operator-visible message, keying tracked with the surface i18n batch

    private final CoreGateway coreGateway;
    private final FailureScreenshotBytesFetcher bytesFetcher;
    private final LlmFallbackChain llmFallbackChain;
    private final AiCallLogWriter aiCallLogWriter;
    private final OcrTextFallbackReader ocrFallbackReader;
    private final TaskProcessEventStore eventStore;
    private final VisionRunRecorder visionRunRecorder;
    private final VisionMaterialArchive visionMaterialArchive;
    private final VisionPromptFamilyReader promptFamilyReader;
    private final ProjectLlmRouter llmRouter;

    /** Job kind on the shared process-event door for image transcription runs. */
    static final String EVENT_JOB_KIND = "doc-image-parse";

    /** Seam without the material archive (pure-chain tests). */
    public DocumentImageTranscriberImpl(CoreGateway coreGateway,
                                        FailureScreenshotBytesFetcher bytesFetcher,
                                        LlmFallbackChain llmFallbackChain,
                                        AiCallLogWriter aiCallLogWriter,
                                        OcrTextFallbackReader ocrFallbackReader,
                                        TaskProcessEventStore eventStore,
                                        VisionRunRecorder visionRunRecorder,
                                        ProjectLlmRouter llmRouter) {
        this(coreGateway, bytesFetcher, llmFallbackChain, aiCallLogWriter, ocrFallbackReader,
                eventStore, visionRunRecorder, null, null, llmRouter);
    }

    /** Seam without the prompt-family reader: both faces answer their built-in contract. */
    public DocumentImageTranscriberImpl(CoreGateway coreGateway,
                                        FailureScreenshotBytesFetcher bytesFetcher,
                                        LlmFallbackChain llmFallbackChain,
                                        AiCallLogWriter aiCallLogWriter,
                                        OcrTextFallbackReader ocrFallbackReader,
                                        TaskProcessEventStore eventStore,
                                        VisionRunRecorder visionRunRecorder,
                                        VisionMaterialArchive visionMaterialArchive,
                                        ProjectLlmRouter llmRouter) {
        this(coreGateway, bytesFetcher, llmFallbackChain, aiCallLogWriter, ocrFallbackReader,
                eventStore, visionRunRecorder, visionMaterialArchive, null, llmRouter);
    }

    @Autowired
    public DocumentImageTranscriberImpl(CoreGateway coreGateway,
                                        FailureScreenshotBytesFetcher bytesFetcher,
                                        LlmFallbackChain llmFallbackChain,
                                        AiCallLogWriter aiCallLogWriter,
                                        OcrTextFallbackReader ocrFallbackReader,
                                        TaskProcessEventStore eventStore,
                                        VisionRunRecorder visionRunRecorder,
                                        VisionMaterialArchive visionMaterialArchive,
                                        VisionPromptFamilyReader promptFamilyReader,
                                        ProjectLlmRouter llmRouter) {
        this.coreGateway = coreGateway;
        this.bytesFetcher = bytesFetcher;
        this.llmFallbackChain = llmFallbackChain;
        this.aiCallLogWriter = aiCallLogWriter;
        this.ocrFallbackReader = ocrFallbackReader;
        this.eventStore = eventStore;
        this.visionRunRecorder = visionRunRecorder;
        this.visionMaterialArchive = visionMaterialArchive;
        this.promptFamilyReader = promptFamilyReader;
        this.llmRouter = llmRouter;
    }

    /**
     * Head the verbatim-transcription leg sends this run. The published family
     * wins when one is released; otherwise the face keeps its built-in
     * contract. No governance switch sits in front of this read: the previous
     * behaviour was always the contract, so a closed position could only ever
     * produce a worse transcript.
     */
    VisionPromptFamilyReader.ResolvedFamily resolveTranscribeFamily() {
        return promptFamilyReader == null
                ? new VisionPromptFamilyReader.ResolvedFamily(TRANSCRIBE_RULES, null,
                        VisionPromptFamilyReader.SOURCE_BUILTIN)
                : promptFamilyReader.resolve(VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT,
                        TRANSCRIBE_RULES, null);
    }

    /** Head the embedded-prototype summary leg sends this run, same tiering. */
    VisionPromptFamilyReader.ResolvedFamily resolveSummaryFamily() {
        return promptFamilyReader == null
                ? new VisionPromptFamilyReader.ResolvedFamily(PROTOTYPE_SUMMARY_RULES, null,
                        VisionPromptFamilyReader.SOURCE_BUILTIN)
                : promptFamilyReader.resolve(VisionOutputSchema.Feature.PROTOTYPE_SUMMARY,
                        PROTOTYPE_SUMMARY_RULES, null);
    }

    @Override
    public ImageTranscribeOutcome transcribe(long documentId, long projectId, String parseToken) {
        String jobRef = String.valueOf(documentId);
        String fileType = String.valueOf(coreGateway.getDocument(documentId).get("fileType"));
        if (DocumentFileTypes.TYPE_PDF.equals(fileType)) {
            return transcribeScannedPdf(documentId, projectId, parseToken, jobRef);
        }
        eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                "转录启动：文档 " + documentId + " 进入两级转录（视觉逐字转录优先，OCR 引擎兜底）",
                null);
        if (!DocumentFileTypes.isImage(fileType)) {
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "error",
                    "转录结束：失败——文件类型不是图片族（当前 " + fileType + "）", null);
            return ImageTranscribeOutcome.fail("文档文件类型不是图片族（当前类型 " + fileType
                    + "），转录通道仅受理 png/jpg/webp/gif/bmp 原件");
        }
        int maxBytes = intConfig("ai.doc.image.max-mb", 10) * 1024 * 1024;
        byte[] bytes;
        try {
            String viewUrl = coreGateway.imageOriginalViewUrl(documentId);
            bytes = bytesFetcher.fetch(viewUrl, maxBytes);
        } catch (RuntimeException fetchFailure) {
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "error",
                    "转录结束：失败——读取图片原件失败：" + fetchFailure.getMessage(), null);
            return ImageTranscribeOutcome.fail("读取图片原件失败：" + fetchFailure.getMessage()
                    + "；可在「需求提取」页删除后重新上传该图片");
        }
        return runTwoLevelLeg(bytes, DocumentFileTypes.contentTypeOf(fileType),
                projectId, jobRef, parseToken, "", true);
    }

    /**
     * Scanned-PDF raster leg. Every page is rendered to PNG bytes and fed
     * through the SAME two-level leg as an image document (vision verbatim
     * first, shared OCR fallback second — no second transcription
     * implementation, R40). Pages are stitched into one markdown under
     * per-page headings so the chunk chain keeps page provenance; a refused
     * page stays inline as an honest gap line, and a run where no single page
     * produced text is an honest refusal naming the count, never an empty
     * document. Page-cap and fetch-size gates are the same hot keys that
     * guarded the routing decision, re-checked here because the row may have
     * been uploaded under a looser setting.
     */
    private ImageTranscribeOutcome transcribeScannedPdf(long documentId, long projectId,
                                                        String parseToken, String jobRef) {
        eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                "转录启动：文档 " + documentId + " 为图片版 PDF，进入逐页栅格转录"
                        + "（每页走视觉逐字转录优先、OCR 引擎兜底）",
                null);
        int maxBytes = intConfig("ai.doc.pdf.raster-max-mb", 50) * 1024 * 1024;
        byte[] pdfBytes;
        try {
            String viewUrl = coreGateway.imageOriginalViewUrl(documentId);
            pdfBytes = bytesFetcher.fetch(viewUrl, maxBytes);
        } catch (RuntimeException fetchFailure) {
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "error",
                    "转录结束：失败——读取 PDF 原件失败：" + fetchFailure.getMessage(), null);
            return ImageTranscribeOutcome.fail("读取 PDF 原件失败：" + fetchFailure.getMessage()
                    + "；可在「需求提取」页删除该行后重新上传该 PDF");
        }
        try (PDDocument document = PDDocument.load(pdfBytes)) {
            int pageCount = document.getNumberOfPages();
            if (pageCount == 0) {
                eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "error",
                        "转录结束：失败——该 PDF 内没有任何页面", null);
                return ImageTranscribeOutcome.fail("该 PDF 内没有任何页面，无法栅格转录；"
                        + "可在「需求提取」页删除该行后重新上传有效 PDF");
            }
            int pageCap = intConfig("ai.doc.pdf.raster-max-pages", 100);
            if (pageCount > pageCap) {
                eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "error",
                        "转录结束：失败——共 " + pageCount + " 页，超过单次栅格转录上限 "
                                + pageCap, null);
                return ImageTranscribeOutcome.fail("图片版 PDF 共 " + pageCount
                        + " 页，超过单次栅格转录上限 " + pageCap
                        + "（ai.doc.pdf.raster-max-pages，可在「系统设置」调整上限后重新上传）");
            }
            int dpi = clamp(intConfig("ai.doc.pdf.raster-dpi", 150), 72, 400);
            PDFRenderer renderer = new PDFRenderer(document);
            StringBuilder markdown = new StringBuilder();
            int failedPages = 0;
            String lastPageError = null;
            for (int i = 0; i < pageCount; i++) {
                String phase = "第 " + (i + 1) + " 页";
                ImageTranscribeOutcome page;
                try {
                    page = runTwoLevelLeg(renderPagePng(renderer, i, dpi), "image/png",
                            projectId, jobRef, parseToken, phase, false);
                } catch (java.io.IOException renderFailure) {
                    page = ImageTranscribeOutcome.fail("页面栅格化失败：" + describe(renderFailure));
                }
                markdown.append("## 第 ").append(i + 1).append(" 页\n\n");
                if (page.success()) {
                    markdown.append(page.markdown()).append("\n\n");
                    eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                            phase + "转录完成：" + page.markdown().length()
                                    + " 字符（来源 " + page.sourceType() + "）",
                            null);
                } else {
                    failedPages++;
                    lastPageError = page.errorMsg();
                    markdown.append("> ").append(phase)
                            .append("未能转录，该页内容缺失：").append(lastPageError)
                            .append("\n\n");
                }
            }
            if (failedPages == pageCount) {
                eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "error",
                        "转录结束：失败——全部 " + pageCount + " 页均未转录成功"
                                + "（末页原因：" + lastPageError + "）", null);
                return ImageTranscribeOutcome.fail("全部 " + pageCount
                        + " 页均未转录成功（末页原因：" + lastPageError
                        + "）。" // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
                        + ProjectLlmRouter.MISSING_VISUAL_ROW_MESSAGE
                        + "；或在「需求提取」页删除该行后换更清晰的 PDF 重新上传"); // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
            }
            int donePages = pageCount - failedPages;
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                    "转录结束：栅格转录完成 " + donePages + "/" + pageCount + " 页"
                            + (failedPages > 0 ? "（" + failedPages + " 页按缺失如实标注）" : "")
                            + "，共 " + markdown.length() + " 字符进入提取链",
                    null);
            return ImageTranscribeOutcome.ok(markdown.toString(), "raster-pdf");
        } catch (Exception pdfFailure) {
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "error",
                    "转录结束：失败——PDF 解析失败：" + describe(pdfFailure), null);
            return ImageTranscribeOutcome.fail("PDF 解析失败：" + describe(pdfFailure)
                    + "；可在「需求提取」页删除该行后重新上传（损坏文件需先在本地修复）");
        }
    }

    /** Render one page at the gated density and re-encode it as PNG bytes. */
    private static byte[] renderPagePng(PDFRenderer renderer, int pageIndex, int dpi)
            throws java.io.IOException {
        BufferedImage page = renderer.renderImageWithDPI(pageIndex, dpi, ImageType.RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(page, "png", out);
        return out.toByteArray();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String describe(Throwable failure) {
        return failure.getMessage() == null
                ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    /**
     * One two-level transcription pass over a single image payload: the
     * shared pixel gate, then the vision verbatim leg, then the shared OCR
     * fallback leg. {@code phase} prefixes every intermediate event frame
     * (empty for a whole-image document, a per-page label otherwise) so both
     * callers ride one implementation (R40);
     * {@code announceTerminal} keeps the legacy run-level closing frames
     * for the document caller only — the PDF caller announces once for the
     * whole run.
     */
    private ImageTranscribeOutcome runTwoLevelLeg(byte[] rawBytes, String mime, long projectId,
                                                  String jobRef, String parseToken,
                                                  String phase, boolean announceTerminal) {
        byte[] bytes = downscaleIfOversized(rawBytes,
                intConfig("ai.doc.image.downscale-max-px", 4096));

        String visionError = null;
        boolean visionRouted = SysConfigBooleans.on(coreGateway.getSysConfig("ai.vision.enabled"));
        String model = trimToNull(llmRouter.visualModelName(projectId));
        if (visionRouted && model != null) {
            VisionPromptFamilyReader.ResolvedFamily head = resolveTranscribeFamily();
            long runId = visionRunRecorder.begin(
                    VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT.token(),
                    VisionFeatureRegistry.TARGET_DOCUMENT_IMAGE, jobRef,
                    VisionRunRecorder.digest(bytes), model, head.promptVersion());
            if (visionMaterialArchive != null) {
                visionMaterialArchive.archive(VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT.token(),
                        VisionFeatureRegistry.TARGET_DOCUMENT_IMAGE, jobRef, mime, bytes);
            }
            try {
                String dataUrl = "data:" + mime + ";base64,"
                        + Base64.getEncoder().encodeToString(bytes);
                LlmChatHandle handle = llmFallbackChain.chatHandle(
                        ChatCompletionRequest.of(model, List.of(
                                new ChatMessage("system", head.head()),
                                ChatMessage.userVision("请按上述规则转录这张文档图片。", dataUrl))),
                        projectId, null);
                aiCallLogWriter.insert(projectId, handle.result().provider(),
                        handle.result().model(), FUNCTION_NAME,
                        handle.result().promptTokens(), handle.result().completionTokens(),
                        handle.result().latencyMs());
                String content = handle.result().content() == null
                        ? "" : handle.result().content().strip();
                if (content.isEmpty()) {
                    visionRunRecorder.sealFailed(runId, "vision.transcribe.empty",
                            EMPTY_TRANSCRIPT_REASON, VisionRunRecorder.latencyOf(handle));
                    visionError = EMPTY_TRANSCRIPT_REASON;
                    eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                            phase + "视觉路未返回内容，转入 OCR 路", null);
                } else {
                    // The contract answer is structure; the text handed to the
                    // chunk chain is its single-source rendering. A free-text
                    // answer degrades to itself (no structure is invented).
                    VisionParseResult parsed = VisionOutputParser.parse(content,
                            VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT);
                    String rendered = VisionSummaryRenderer.render(parsed,
                            VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT);
                    String capped = cap(rendered,
                            intConfig("ai.doc.image.transcribe-max-chars", 20000));
                    eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                            phase + "视觉转录完成：" + capped.length() + " 字符（含截断标注时已按上限收敛）",
                            null);
                    if (announceTerminal) {
                        eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                                "转录结束：视觉路成功，" + capped.length() + " 字符进入提取链", null);
                    }
                    visionRunRecorder.sealSucceeded(runId,
                            parsed.structured() ? parsed.json().toString() : null,
                            handle.result().promptTokens(), handle.result().completionTokens(),
                            VisionRunRecorder.latencyOf(handle));
                    return ImageTranscribeOutcome.ok(capped, "vision-transcribe",
                            parsed.structured() ? parsed.json().toString() : null);
                }
            } catch (RuntimeException visionFailure) {
                visionError = visionFailure.getMessage() == null
                        ? visionFailure.getClass().getSimpleName() : visionFailure.getMessage();
                visionRunRecorder.sealFailed(runId, "vision.transcribe.failed", visionError, null);
                eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                        phase + "视觉路失败：" + visionError + "，转入 OCR 路", null);
            }
        } else if (visionRouted) {
            visionError = "视觉总开关已开但模型目录没有启用的视觉类型行"; // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                    phase + "视觉路不可用（" + visionError + "），转入 OCR 路", null);
        } else {
            visionError = "视觉通道未启用（系统设置 ai.vision.enabled=0）";
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                    phase + "视觉通道未启用，直接走 OCR 路", null);
        }

        OcrFallbackOutcome ocr = ocrFallbackReader.read(bytes, intConfig("ai.ocr.fallback-line-min", 3));
        if (ocr.textDense()) {
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                    phase + "OCR 转录完成：" + ocr.lineCount() + " 行", null);
            if (announceTerminal) {
                eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                        "转录结束：OCR 路成功，" + ocr.lineCount() + " 行进入提取链", null);
            }
            return ImageTranscribeOutcome.ok(ocr.derivedText(), "ocr-transcribe");
        }
        String ocrPart = ocr.failureReason() != null
                ? "OCR 引擎失败：" + ocr.failureReason()
                : OcrTextFallbackReader.sparseReason(ocr.lineCount());
        if (announceTerminal) {
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "error",
                    "转录结束：失败——两条转录路均未成功（视觉路：" + visionError
                            + "；OCR 路：" + ocrPart + "）", null);
        }
        return ImageTranscribeOutcome.fail("两条转录路均未成功——视觉路：" + visionError
                + "；OCR 路：" + ocrPart
                + "。" // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
                + ProjectLlmRouter.MISSING_VISUAL_ROW_MESSAGE
                + "，再在「需求提取」页重新提交该图片"); // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
    }

    /**
     * Embedded-picture semantic leg. Byte fetch reuses the same size gate and
     * downscale primitives as the document leg (one channel for image bytes,
     * R40); the model leg is vision-only. Every run lands its kickoff /
     * per-leg / terminal frame trio on the shared process-event door keyed
     * by the run token, so the asset row keeps a replayable process record.
     */
    @Override
    public ImageTranscribeOutcome transcribeAsset(long imageAssetId, long projectId,
                                                  String parseToken) {
        String jobRef = "asset-" + imageAssetId;
        eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                "原型图摘要启动：内嵌图资产 " + imageAssetId + " 进入语义转录（视觉摘要卡单路）", null);
        byte[] bytes;
        try {
            String viewUrl = coreGateway.imageAssetViewUrl(imageAssetId);
            bytes = bytesFetcher.fetch(viewUrl, intConfig("ai.doc.image.max-mb", 10) * 1024 * 1024);
        } catch (RuntimeException fetchFailure) {
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "error",
                    "原型图摘要结束：失败——读取内嵌图原件失败：" + fetchFailure.getMessage(), null);
            return ImageTranscribeOutcome.fail("读取内嵌图资产 " + imageAssetId
                    + " 的原件失败：" + fetchFailure.getMessage()
                    + "；可在「文档管理」打开该文档的图示清单删除后，重新上传源文档触发采集");
        }
        bytes = downscaleIfOversized(bytes, intConfig("ai.doc.image.downscale-max-px", 4096));

        boolean visionRouted = SysConfigBooleans.on(coreGateway.getSysConfig("ai.vision.enabled"));
        String model = trimToNull(llmRouter.visualModelName(projectId));
        if (!visionRouted || model == null) {
            String why = visionRouted
                    ? "视觉总开关已开但模型目录没有启用的视觉类型行" // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
                    : "视觉通道未启用（系统设置 ai.vision.enabled=0）";
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "error",
                    "原型图摘要结束：失败——" + why, null);
            return ImageTranscribeOutcome.fail(why
                    + "；原型图摘要卡仅由视觉模型产出（OCR 行文本表达不了页面结构，不做冒充）。"
                    + ProjectLlmRouter.MISSING_VISUAL_ROW_MESSAGE // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
                    + "，再重新上传源文档触发该图转录"); // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
        }
        VisionPromptFamilyReader.ResolvedFamily head = resolveSummaryFamily();
        long runId = visionRunRecorder.begin(
                VisionOutputSchema.Feature.PROTOTYPE_SUMMARY.token(),
                VisionFeatureRegistry.TARGET_DOCUMENT_IMAGE, jobRef,
                VisionRunRecorder.digest(bytes), model, head.promptVersion());
        if (visionMaterialArchive != null) {
            visionMaterialArchive.archive(VisionOutputSchema.Feature.PROTOTYPE_SUMMARY.token(),
                    VisionFeatureRegistry.TARGET_DOCUMENT_IMAGE, jobRef,
                    sniffedImageMime(bytes), bytes);
        }
        try {
            String dataUrl = "data:" + sniffedImageMime(bytes) + ";base64,"
                    + Base64.getEncoder().encodeToString(bytes);
            LlmChatHandle handle = llmFallbackChain.chatHandle(
                    ChatCompletionRequest.of(model, List.of(
                            new ChatMessage("system", head.head()),
                            ChatMessage.userVision("请按摘要卡规则输出这张原型图的页面结构。", dataUrl))),
                    projectId, null);
            aiCallLogWriter.insert(projectId, handle.result().provider(),
                    handle.result().model(), ASSET_FUNCTION_NAME,
                    handle.result().promptTokens(), handle.result().completionTokens(),
                    handle.result().latencyMs());
            String content = handle.result().content() == null
                    ? "" : handle.result().content().strip();
            if (content.isEmpty()) {
                visionRunRecorder.sealFailed(runId, "vision.summary.empty",
                        EMPTY_SUMMARY_REASON, VisionRunRecorder.latencyOf(handle));
                eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "error",
                        "原型图摘要结束：失败——视觉模型未返回任何摘要内容", null);
                return ImageTranscribeOutcome.fail("视觉模型未返回任何摘要内容"
                        + "（模型 " + model + "）；" // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
                        + ProjectLlmRouter.MISSING_VISUAL_ROW_MESSAGE
                        + "，再重新上传源文档触发该图转录"); // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
            }
            VisionParseResult parsedCard = VisionOutputParser.parse(content,
                    VisionOutputSchema.Feature.PROTOTYPE_SUMMARY);
            String renderedCard = VisionSummaryRenderer.render(parsedCard,
                    VisionOutputSchema.Feature.PROTOTYPE_SUMMARY);
            VisionSummaryCapResult cappedCard = VisionSummarySectionCapper.cap(renderedCard,
                    intConfig("ai.doc.image.summary-max-chars", 12000),
                    intConfig("ai.doc.image.summary.section-max-chars", 2000),
                    intConfig("ai.doc.image.summary.annotation-max-chars", 6000));
            String capped = cappedCard.text();
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                    "原型图摘要结束：成功，" + capped.length() + " 字符摘要卡进入图文匹配"
                            + truncationNote(cappedCard), null); // no-cjk-keep: operator-visible progress line, keying tracked with the surface i18n batch
            ImageTranscribeOutcome booked = ImageTranscribeOutcome.ok(capped, "vision-summary",
                    parsedCard.structured() ? parsedCard.json().toString() : null);
            visionRunRecorder.sealSucceeded(runId,
                    parsedCard.structured() ? parsedCard.json().toString() : null,
                    handle.result().promptTokens(), handle.result().completionTokens(),
                    VisionRunRecorder.latencyOf(handle));
            return withOcrArchive(booked, bytes, jobRef, parseToken);
        } catch (RuntimeException visionFailure) {
            String reason = visionFailure.getMessage() == null
                    ? visionFailure.getClass().getSimpleName() : visionFailure.getMessage();
            visionRunRecorder.sealFailed(runId, "vision.summary.failed", reason, null);
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "error",
                    "原型图摘要结束：失败——视觉调用异常：" + reason, null);
            return ImageTranscribeOutcome.fail("视觉模型调用失败：" + reason
                    + "；" // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
                    + ProjectLlmRouter.MISSING_VISUAL_ROW_MESSAGE
                    + "，再重新上传源文档触发该图转录"); // no-cjk-keep: user-facing refusal path sentence (R63), backend locale migration is a separate registered batch
        }
    }

    /**
     * Archive the OCR text layer of the same picture bytes the summary ran on.
     * Collection is a side channel: it is switchable
     * ({@code ai.doc.image.ocr-archive}), and any failure lands as a status
     * plus the named reason on the receipt — the summary never fails because
     * the archive leg did.
     */
    private ImageTranscribeOutcome withOcrArchive(ImageTranscribeOutcome outcome, byte[] bytes,
                                                  String jobRef, String parseToken) {
        if (!SysConfigBooleans.on(coreGateway.getSysConfig("ai.doc.image.ocr-archive"))) {
            return outcome;
        }
        OcrArchiveResult ocr = ocrFallbackReader.archive(bytes);
        if (ocr.failureReason() != null) {
            String reason = ocr.failureReason().length() > 460
                    ? ocr.failureReason().substring(0, 460) : ocr.failureReason();
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                    "OCR 文本层未留档：引擎读取失败——" + reason + "（摘要已正常产出，不影响本次结果）",
                    null); // no-cjk-keep: operator-visible progress line, keyed with the surface i18n batch
            return outcome.withOcr(null, OcrTextFallbackReader.ENGINE_NAME,
                    ImageTranscribeOutcome.OCR_FAILED, reason);
        }
        if (!ocr.hasText()) {
            eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                    "OCR 文本层未留档：引擎未读到可用文字（0 行），摘要已正常产出",
                    null); // no-cjk-keep: operator-visible progress line, keyed with the surface i18n batch
            return outcome.withOcr(null, OcrTextFallbackReader.ENGINE_NAME,
                    ImageTranscribeOutcome.OCR_EMPTY, "引擎未读到可用文字（0 行）");
        }
        eventStore.record(EVENT_JOB_KIND, jobRef, parseToken, "step",
                "OCR 文本层已留档：" + ocr.lineCount() + " 行 / " + ocr.text().length()
                        + " 字符，可在图文对比窗「OCR 文本」页签核对",
                null); // no-cjk-keep: operator-visible progress line, keyed with the surface i18n batch
        return outcome.withOcr(ocr.text(), OcrTextFallbackReader.ENGINE_NAME,
                ImageTranscribeOutcome.OCR_ARCHIVED, null);
    }

    /**
     * Magic-byte sniff for the data-url mime of fetched bytes. Harvested
     * assets keep their original encoding, and a wrong declared mime breaks
     * strict providers; unknown shapes are declared png, the one spelling
     * {@link #downscaleIfOversized} can guarantee when it re-encodes.
     */
    static String sniffedImageMime(byte[] bytes) {
        if (bytes == null || bytes.length < 12) {
            return "image/png";
        }
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P') {
            return "image/png";
        }
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8) {
            return "image/jpeg";
        }
        if (bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F') {
            return "image/gif";
        }
        if (bytes[0] == 'B' && bytes[1] == 'M') {
            return "image/bmp";
        }
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "image/webp";
        }
        return "image/png";
    }

    /** Hot key integer read with an in-range fallback; garbage never means 0. */
    private int intConfig(String key, int fallback) {
        String raw = coreGateway.getSysConfig(key);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(raw.trim());
            return parsed > 0 ? parsed : fallback;
        } catch (NumberFormatException malformed) {
            return fallback;
        }
    }

    private static String trimToNull(String raw) {
        return raw == null || raw.isBlank() ? null : raw.trim();
    }

    /**
     * Honest note for the progress line: every section the quota pass cut or
     * dropped must be named, so a shorter card can never read as a complete one.
     */
    private static String truncationNote(VisionSummaryCapResult result) {
        if (!result.truncated()) {
            return "";
        }
        StringBuilder note = new StringBuilder("；超出配额已按节处理");
        if (!result.truncatedSections().isEmpty()) {
            note.append("，节内截断：").append(String.join("、", result.truncatedSections()));
        }
        if (!result.droppedSections().isEmpty()) {
            note.append("，超总量略去：").append(String.join("、", result.droppedSections()));
        }
        return note.toString(); // no-cjk-keep: operator-visible progress wording, keyed with the surface i18n batch
    }

    /** Cap with an on-screen honest note (a silently cut transcription would fake completeness). */
    private static String cap(String content, int maxChars) {
        if (content.length() <= maxChars) {
            return content;
        }
        String note = "…（转录超过上限 " + maxChars + " 字符已截断）";
        return content.substring(0, Math.max(0, maxChars - note.length())) + note;
    }

    /**
     * Clamp the longest side to {@code maxSidePx} before the bytes leave the
     * box. Encoders stay limited to png/jpeg (universal support); a format
     * ImageIO cannot decode (e.g. webp) or any IO failure travels untouched
     * to the provider instead of failing the whole run — the size guard is an
     * optimization, not a gate.
     */
    static byte[] downscaleIfOversized(byte[] bytes, int maxSidePx) {
        if (maxSidePx <= 0) {
            return bytes;
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null) {
                return bytes;
            }
            int width = image.getWidth();
            int height = image.getHeight();
            long longest = Math.max(width, height);
            if (longest <= maxSidePx) {
                return bytes;
            }
            int targetWidth = Math.max(1, (int) (width * (long) maxSidePx / longest));
            int targetHeight = Math.max(1, (int) (height * (long) maxSidePx / longest));
            BufferedImage scaled = new BufferedImage(targetWidth, targetHeight,
                    BufferedImage.TYPE_INT_RGB);
            Graphics2D g = scaled.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image, 0, 0, targetWidth, targetHeight, null);
            } finally {
                g.dispose();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (ImageIO.write(scaled, "png", out)) {
                return out.toByteArray();
            }
            return bytes;
        } catch (Exception decodeFailure) {
            return bytes;
        }
    }
}
