package com.sixbean.testpike.aiservice.helpintl.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlChapter;
import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlTranslateRequest;
import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlTranslateResponse;
import com.sixbean.testpike.aiservice.helpintl.domain.component.HelpIntlPromptTemplate;
import com.sixbean.testpike.aiservice.helpintl.domain.service.HelpIntlTranslateService;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import com.sixbean.testpike.common.util.JsonOutputExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Help-content language completion through one synchronous reasoning call
 * (R82 first layer). Help is a system-level asset, so routing and cost
 * attribution ride the shared system project id and the provider budget of the
 * LLM hop keeps the model-request floor already enforced inside the fallback
 * chain (R56 ledger face). A malformed or incomplete model answer is refused
 * as AI_FORMAT_ERROR — nothing half-translated reaches the caller.
 */
@Service
public class HelpIntlTranslateServiceImpl implements HelpIntlTranslateService {

    private static final Logger log = LoggerFactory.getLogger(HelpIntlTranslateServiceImpl.class);

    /** Hot switch row (V740, factory on) checked fresh per call. */
    public static final String KEY_SWITCH = "ai.help.intl-completion";
    /** Cost-ledger function token of this channel (stable, greppable). */
    public static final String FUNCTION_NAME = "help_intl_completion";
    /** Help chapters are system-level: routing/budget attribute to the system project. */
    static final long SYSTEM_PROJECT_ID = 0L;
    /** The authoritative corpus language of the completion channel. */
    static final String SOURCE_LANG = "zh";
    /** Runaway cap for whole-chapter authoring answers (novice pages need few chapters). */
    static final int MAX_AUTHORED_CHAPTERS = 8;

    private final CoreGateway coreGateway;
    private final LlmFallbackChain llmFallbackChain;
    private final ProjectLlmRouter projectLlmRouter;
    private final AiCallLogWriter aiCallLogWriter;
    private final ObjectMapper objectMapper;
    private final HelpIntlPromptTemplate promptTemplate;

    public HelpIntlTranslateServiceImpl(CoreGateway coreGateway, LlmFallbackChain llmFallbackChain,
                                        ProjectLlmRouter projectLlmRouter, AiCallLogWriter aiCallLogWriter,
                                        ObjectMapper objectMapper, HelpIntlPromptTemplate promptTemplate) {
        this.coreGateway = coreGateway;
        this.llmFallbackChain = llmFallbackChain;
        this.projectLlmRouter = projectLlmRouter;
        this.aiCallLogWriter = aiCallLogWriter;
        this.objectMapper = objectMapper;
        this.promptTemplate = promptTemplate;
    }

    @Override
    public HelpIntlTranslateResponse translate(HelpIntlTranslateRequest request) {
        assertSwitchOn();
        if (request == null || blank(request.domainCode())) {
            throw new ServiceException(
                    "domainCode is required: pass the help domain whose chapters are completed",
                    BizErrorCode.VALIDATION_ERROR);
        }
        String target = request.targetLang() == null
                ? "" : request.targetLang().strip().toLowerCase(Locale.ROOT);
        if (target.isEmpty()) {
            throw new ServiceException(
                    "targetLang is required: pass the interface language the help reader expects",
                    BizErrorCode.VALIDATION_ERROR);
        }
        Set<Integer> wanted = new HashSet<>();
        boolean authoring = request.authoring();
        if (authoring) {
            // Whole-chapter authoring (R82 second layer): the domain has no corpus in
            // any language, so the model writes fresh chapters in the requested
            // language from the supplied material. Source chapters never travel
            // on this branch — mixing the two modes would hide caller bugs.
            if (request.chapters() != null && !request.chapters().isEmpty()) {
                throw new ServiceException(
                        "authoring mode takes no source chapters: an already-populated domain "
                                + "is completed through translation instead",
                        BizErrorCode.VALIDATION_ERROR);
            }
        } else {
            if (SOURCE_LANG.equals(target)) {
                throw new ServiceException(
                        "targetLang must differ from the authoritative source language zh; "
                                + "the source corpus never completes itself",
                        BizErrorCode.VALIDATION_ERROR);
            }
            if (request.chapters() == null || request.chapters().isEmpty()) {
                throw new ServiceException(
                        "chapters is empty: pass the source chapters to translate, or set "
                                + "authoring=true so whole chapters are written for a domain "
                                + "that has no help corpus yet",
                        BizErrorCode.VALIDATION_ERROR);
            }
            for (HelpIntlChapter chapter : request.chapters()) {
                if (chapter == null || chapter.sortNo() == null
                        || blank(chapter.title()) || blank(chapter.bodyMd())) {
                    throw new ServiceException(
                            "every source chapter needs sortNo, title and bodyMd before translation",
                            BizErrorCode.VALIDATION_ERROR);
                }
                wanted.add(chapter.sortNo());
            }
        }

        String model = projectLlmRouter.route(SYSTEM_PROJECT_ID).modelName();
        LlmChatHandle handle = llmFallbackChain.chatHandle(
                ChatCompletionRequest.of(model, promptTemplate.messages(request)),
                SYSTEM_PROJECT_ID, null);
        aiCallLogWriter.insert(SYSTEM_PROJECT_ID, handle.result().provider(),
                handle.result().model(), FUNCTION_NAME,
                handle.result().promptTokens(), handle.result().completionTokens(),
                handle.result().latencyMs());

        List<HelpIntlChapter> chapters = parseChapters(handle.result().content(), authoring ? null : wanted);
        log.info("help language completion domain={} target={} authoring={} chapters={} model={}",
                request.domainCode(), target, authoring, chapters.size(), handle.result().model());
        return new HelpIntlTranslateResponse(request.domainCode().strip(), target, chapters,
                handle.result().model());
    }

    private void assertSwitchOn() {
        if (!SysConfigBooleans.on(coreGateway.getSysConfig(KEY_SWITCH))) {
            throw new ServiceException(
                    DenialGuidanceFrame.switchClosed("help chapter language completion", KEY_SWITCH),
                    BizErrorCode.FORBIDDEN);
        }
    }

    /**
     * Strict contract: parseable JSON, non-empty chapters array, numeric unique
     * sortNo, title/body present. Translation mode additionally requires exact
     * coverage of the requested sortNo set (wanted != null); authoring mode
     * (wanted == null) additionally caps the chapter count so a runaway answer
     * is refused instead of flooding the corpus.
     */
    private List<HelpIntlChapter> parseChapters(String content, Set<Integer> wanted) {
        JsonNode parsed;
        try {
            parsed = objectMapper.readTree(JsonOutputExtractor.extractJson(content));
        } catch (Exception e) {
            throw new ServiceException(
                    "the model answer is not parseable JSON, so this completion run is discarded; "
                            + "the next help open retries it",
                    BizErrorCode.AI_FORMAT_ERROR);
        }
        JsonNode array = parsed == null ? null : parsed.path("chapters");
        if (array == null || !array.isArray() || array.isEmpty()) {
            throw new ServiceException(
                    "the model answer carries no chapters array, so this completion run is discarded",
                    BizErrorCode.AI_FORMAT_ERROR);
        }
        if (wanted == null && array.size() > MAX_AUTHORED_CHAPTERS) {
            throw new ServiceException(
                    "the authored answer carries " + array.size() + " chapters (cap "
                            + MAX_AUTHORED_CHAPTERS + "), so this generation run is discarded",
                    BizErrorCode.AI_FORMAT_ERROR);
        }
        List<HelpIntlChapter> chapters = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (JsonNode node : array) {
            JsonNode sort = node.path("sortNo");
            if (!sort.canConvertToInt()) {
                throw new ServiceException(
                        "a returned chapter carries no numeric sortNo, so this completion run "
                                + "cannot be stored",
                        BizErrorCode.AI_FORMAT_ERROR);
            }
            int sortNo = sort.asInt();
            String title = node.path("title").isTextual() ? node.path("title").asText().strip() : "";
            String body = node.path("bodyMd").isTextual() ? node.path("bodyMd").asText() : "";
            if (title.isEmpty() || body.isBlank() || !seen.add(sortNo)) {
                throw new ServiceException(
                        "a returned chapter has an empty title/body or a duplicated sortNo "
                                + "(sortNo=" + sortNo + "), so this completion run is discarded",
                        BizErrorCode.AI_FORMAT_ERROR);
            }
            chapters.add(new HelpIntlChapter(sortNo, title, body));
        }
        if (wanted != null && !seen.equals(wanted)) {
            throw new ServiceException(
                    "the model answer does not cover exactly the requested chapter set "
                            + "(missing or invented sortNo values), so this completion run is discarded",
                    BizErrorCode.AI_FORMAT_ERROR);
        }
        chapters.sort(Comparator.comparingInt(HelpIntlChapter::sortNo));
        return chapters;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
