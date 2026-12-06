package com.sixbean.testpike.aiservice.helpintl.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.aichat.domain.component.ChatBehaviorDirectives;
import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlChapter;
import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlTranslateRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Clause intake of the help language completion leg. The mechanical corpus
 * conversion takes exactly the clauses that apply to it: one output-language
 * clause from the shared single source on the English track (the product's
 * other display track), and no failure-transparency kernel invariant — there
 * are no tool steps and no self-counted figures on this leg. The JSON answer
 * shape stays the leg's own format clause, so the strict parser keeps its
 * contract either way.
 */
class HelpIntlPromptTemplateClauseTest {

    private final HelpIntlPromptTemplate template = new HelpIntlPromptTemplate(new ObjectMapper());

    private static HelpIntlTranslateRequest translation(String targetLang) {
        return new HelpIntlTranslateRequest("docs-sets", targetLang,
                List.of(new HelpIntlChapter(1, "What you can do here", "Body text")), false, null);
    }

    @Test
    void englishTargetTakesExactlyOneSharedOutputLanguageClause() {
        List<ChatMessage> messages = template.messages(translation("en"));

        ChatMessage system = messages.get(0);
        assertEquals("system", system.role());
        assertTrue(system.content().contains(ChatBehaviorDirectives.OUTPUT_LANGUAGE_LINE),
                "the shared output-language clause must ride on the English track");
        assertTrue(system.content().contains("English"),
                "the clause must name the requested target track");
        assertEquals(1, countOccurrences(system.content(), ChatBehaviorDirectives.OUTPUT_LANGUAGE_LINE),
                "the clause rides exactly once");
        assertTrue(system.content().contains("\"chapters\""),
                "the JSON answer shape stays in the head as the format clause");
    }

    @Test
    void kernelInvariantIsNotAppliedToThisMechanicalConversion() {
        String system = template.messages(translation("en")).get(0).content();

        assertEquals(0, BehaviorKernelAssembly.kernelClauseCount(system),
                "a mechanical conversion carries no failure-transparency invariant");
    }

    @Test
    void otherTargetLanguagesKeepTheirOwnTargetLineWithoutTheClause() {
        List<ChatMessage> messages = template.messages(translation("de"));

        ChatMessage system = messages.get(0);
        assertFalse(system.content().contains(ChatBehaviorDirectives.OUTPUT_LANGUAGE_LINE),
                "the two-track clause must not name the wrong tongue for another target");
        assertTrue(messages.get(1).content().contains("Translate every chapter into de"),
                "the prompt's own target line stays authoritative for other languages");
    }

    @Test
    void authoringBranchTakesTheSameClauseRule() {
        HelpIntlTranslateRequest authoring = new HelpIntlTranslateRequest("docs-sets", "en",
                null, true, "page material");

        String system = template.messages(authoring).get(0).content();

        assertEquals(1, countOccurrences(system, ChatBehaviorDirectives.OUTPUT_LANGUAGE_LINE));
        assertEquals(0, BehaviorKernelAssembly.kernelClauseCount(system));
        assertTrue(system.contains("\"chapters\""), "the JSON answer shape stays in the head");
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        for (int i = text.indexOf(needle); i >= 0; i = text.indexOf(needle, i + needle.length())) {
            count++;
        }
        return count;
    }
}
