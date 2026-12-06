package com.sixbean.testpike.aiservice.helpintl.domain.component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.aichat.domain.component.ChatBehaviorDirectives;
import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlTranslateRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/**
 * Prompt contract for the help-content language completion channel (R82). The
 * Chinese chapter set is authoritative: the model must produce a semantically
 * equivalent target-language set that keeps the beginner-oriented section
 * skeleton (R61 six-section corpus shape), the full information volume and one
 * consistent product glossary. Literal Chinese section names and glossary terms
 * below are authoritative corpus tokens the model has to match against — they
 * are business content literals, not code text.
 */
@Component
public class HelpIntlPromptTemplate {

    /** Authoritative zh section headings -> fixed en headings (single source, corpus R61 shape). */
    static final List<String[]> SECTION_HEADINGS = List.of(
            new String[] {"这一页能做什么", "What you can do here"}, // no-cjk-keep: authoritative zh section heading literal
            new String[] {"总体流程", "Overall workflow"}, // no-cjk-keep: authoritative zh section heading literal
            new String[] {"怎么用（按操作顺序）", "How to use it, step by step"}, // no-cjk-keep: authoritative zh section heading literal
            new String[] {"操作背后系统做了什么", "What the system does behind each step"}, // no-cjk-keep: authoritative zh section heading literal
            new String[] {"常见问题", "Frequently asked questions"}); // no-cjk-keep: authoritative zh section heading literal

    /** Recurring product terms -> fixed target-language wording (term-ledger alignment face). */
    static final List<String[]> GLOSSARY = List.of(
            new String[] {"测试用例", "test case"}, // no-cjk-keep: glossary source term literal
            new String[] {"用例评审", "case review"}, // no-cjk-keep: glossary source term literal
            new String[] {"草案确认", "draft confirmation"}, // no-cjk-keep: glossary source term literal
            new String[] {"需求提取", "requirement extraction"}, // no-cjk-keep: glossary source term literal
            new String[] {"文档集", "document set"}, // no-cjk-keep: glossary source term literal
            new String[] {"模型配置", "model configuration"}, // no-cjk-keep: glossary source term literal
            new String[] {"执行器", "executor"}, // no-cjk-keep: glossary source term literal
            new String[] {"系统管理", "System Management"}, // no-cjk-keep: glossary source term literal
            new String[] {"系统配置", "System Configuration"}, // no-cjk-keep: glossary source term literal
            new String[] {"帮助中心", "Help Center"}); // no-cjk-keep: glossary source term literal

    public static final String SYSTEM = """
            You translate in-product help chapters of testPike, an AI test-case \
            generation and review platform, from the authoritative source language \
            into the requested target language for end users (novice testers).

            Output rules (any violation makes the whole answer unusable):
            1) Output exactly one JSON object and nothing else:
               {"chapters":[{"sortNo":<int>,"title":"...","bodyMd":"..."}]}
            2) Return one entry for every input chapter with the same sortNo value. \
               Never merge, split, drop or invent chapters.
            3) bodyMd keeps the full source information: every step, section, number, \
               example, warning and FAQ item survives the translation. Do not \
               summarize, do not add content, keep markdown structure intact.
            4) Section headings follow this fixed family (map the source heading to \
               the target wording; keep source chapters that already use the target \
               wording unchanged):
            """ + renderPairs(SECTION_HEADINGS) + """
            5) Recurring product terms keep this glossary; translate any other \
               recurring concept once and reuse the same wording everywhere:
            """ + renderPairs(GLOSSARY) + """
            6) Keep technical literals verbatim: API paths, config keys, parameter \
               names and action codes (app.* / web.*). Quoted on-screen UI literals \
               take the product's English UI label wording.
            7) Write for a novice: plain, direct, task-oriented sentences; no \
               internal engineering vocabulary.
            """;

    private final ObjectMapper objectMapper;

    /**
     * Authoring contract (R82 second layer): the domain has no corpus in any
     * language, so the model writes whole beginner-oriented chapters in the
     * requested language. Same output JSON contract as translation, so the
     * parsing door stays single-source. Material discipline: the model may
     * ground on-screen labels and workflow steps only on the supplied material
     * and the shared glossary — invented config keys, endpoints or button names
     * are what the pending-review ledger is there to catch, so they stay out.
     */
    public static final String AUTHORING_SYSTEM = """
            You write in-product help chapters for testPike, an AI test-case \
            generation and review platform, for end users (novice testers). The help \
            domain has no documentation in any language yet, so you author it from \
            scratch in the requested language.

            Output rules (any violation makes the whole answer unusable):
            1) Output exactly one JSON object and nothing else:
               {"chapters":[{"sortNo":<int>,"title":"...","bodyMd":"..."}]}
            2) Write between 2 and 8 chapters with consecutive sortNo values starting at 1.
            3) Each chapter body follows this section skeleton, using the headings of \
               the requested language verbatim as markdown level-2 sections:
            """ + renderPairs(SECTION_HEADINGS) + """
               Chapter titles name one task of the page; together the chapters cover \
               the page end to end without repeating a section.
            4) Ground every concrete claim (buttons, fields, flows) on the supplied \
               domain material. If the material is thin, keep the wording general and \
               accurate; never invent API paths, configuration keys or menu entries.
            5) Recurring product terms keep this glossary:
            """ + renderPairs(GLOSSARY) + """
            6) Write for a novice: plain, direct, task-oriented sentences; no \
               internal engineering vocabulary.
            """;

    public HelpIntlPromptTemplate(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** System head plus one user message carrying the source chapters as compact JSON. */
    public List<ChatMessage> messages(HelpIntlTranslateRequest request) {
        return request.authoring() ? authoringMessages(request) : translationMessages(request);
    }

    private List<ChatMessage> authoringMessages(HelpIntlTranslateRequest request) {
        String material = blankish(request.domainMaterial())
                ? "(no extra material supplied — author from the domain code and product context)"
                : request.domainMaterial();
        String user = "domainCode=" + request.domainCode()
                + "\nlanguage=" + request.targetLang()
                + "\ndomainMaterial=\n" + material
                + "\nAuthor the whole help chapter set for this domain in " + request.targetLang()
                + " following the output contract above.";
        return List.of(new ChatMessage("system",
                        withLanguageClause(AUTHORING_SYSTEM, request.targetLang())),
                new ChatMessage("user", user));
    }

    private List<ChatMessage> translationMessages(HelpIntlTranslateRequest request) {
        String user;
        try {
            user = "domainCode=" + request.domainCode()
                    + "\ntargetLanguage=" + request.targetLang()
                    + "\nsourceChaptersJson=" + objectMapper.writeValueAsString(request.chapters())
                    + "\nTranslate every chapter into " + request.targetLang()
                    + " following the output contract above.";
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(
                    "help chapters are not serializable for the translation prompt", e);
        }
        return List.of(new ChatMessage("system",
                        withLanguageClause(SYSTEM, request.targetLang())),
                new ChatMessage("user", user));
    }

    /**
     * Output-language clause intake from the shared single source. The shared
     * clause carries the product's two display tracks, so it is appended only
     * when the requested target is the English track; for any other target
     * language the clause would name the wrong tongue and the prompt's own
     * "translate into &lt;target&gt;" line stays authoritative. The
     * failure-transparency kernel invariant is deliberately not applied on this
     * leg: a mechanical corpus conversion has no tool steps and no self-counted
     * figures to be honest about, and the JSON shape above is the leg's format
     * clause.
     */
    static String withLanguageClause(String head, String targetLang) {
        if (blankish(targetLang)) {
            return head;
        }
        boolean englishTrack = "en".equalsIgnoreCase(
                Locale.forLanguageTag(targetLang.trim()).getLanguage());
        return englishTrack
                ? head + ChatBehaviorDirectives.outputLanguageClause(targetLang)
                : head;
    }

    private static boolean blankish(String value) {
        return value == null || value.isBlank();
    }

    private static String renderPairs(List<String[]> pairs) {
        StringBuilder sb = new StringBuilder();
        for (String[] pair : pairs) {
            sb.append("   ").append(pair[0]).append(" -> ").append(pair[1]).append('\n');
        }
        return sb.toString();
    }
}
