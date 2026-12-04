package com.sixbean.testpike.aiservice.vision.domain.component;

import com.sixbean.testpike.aiservice.aichat.domain.component.ChatBehaviorDirectives;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * Single reader for the seven vision faces' prompt families.
 *
 * <p>Each face owns one family row in the prompt-template store, named
 * {@code <face-token>-directives} under the {@code vision} domain, so an
 * operator can rephrase or roll back one face without touching the others. The
 * working head of a face is resolved in a fixed precedence: the published
 * family row, else the face's legacy directive route when it still has one,
 * else the face's built-in contract. Every tier carries the shared kernel
 * invariant clause, and the resolved tier is reported together with the
 * published version so the ledger can pin what the model actually saw.
 *
 * <p>A read fault degrades to the built-in contract instead of failing the
 * analysis: the family is a way to tune wording, never a gate that can take a
 * face down.
 */
@Component
public class VisionPromptFamilyReader {

    /** Prompt-template domain that groups all seven vision families. */
    public static final String VISION_DOMAIN = "vision";

    /** Published (fully released) template status. */
    public static final int PUBLISHED_STATUS = ChatBehaviorDirectives.PUBLISHED_STATUS;

    /** Source token: head came from the face's published family row. */
    public static final String SOURCE_FAMILY = "vision-family";

    /** Source token: head came from the face's legacy directive route. */
    public static final String SOURCE_LEGACY = "legacy-directives";

    /** Source token: head is the face's built-in contract. */
    public static final String SOURCE_BUILTIN = "builtin";

    private static final Logger log = LoggerFactory.getLogger(VisionPromptFamilyReader.class);

    private final CoreGateway coreGateway;

    public VisionPromptFamilyReader(CoreGateway coreGateway) {
        this.coreGateway = coreGateway;
    }

    /**
     * Family name of one face: {@code <face-token>-directives}. The name is
     * derived from the face token so a new face cannot invent a second naming
     * scheme.
     */
    public static String familyName(VisionOutputSchema.Feature feature) {
        return feature.token() + "-directives";
    }

    /**
     * Resolve the head one face sends this run.
     *
     * @param feature         vision face being analysed
     * @param builtinFallback the face's built-in contract, used when nothing is
     *                        published; never yields an empty head
     * @param legacyHead      the face's legacy directive route, or {@code null}
     *                        for faces that never had one
     */
    public ResolvedFamily resolve(VisionOutputSchema.Feature feature, String builtinFallback,
                                  Supplier<String> legacyHead) {
        return resolve(feature, builtinFallback, legacyHead, true);
    }

    /**
     * Resolve the head with the family read explicitly opened or closed. A
     * closed read performs no template lookup at all (an operator who turned
     * the face's template route off must not see a hidden second read) and
     * answers the legacy or built-in tier.
     */
    public ResolvedFamily resolve(VisionOutputSchema.Feature feature, String builtinFallback,
                                  Supplier<String> legacyHead, boolean familyReadAllowed) {
        CoreGateway.PromptTemplateBrief familyRow = familyReadAllowed ? readFamily(feature) : null;
        if (familyRow != null && familyRow.content() != null && !familyRow.content().isBlank()) {
            return new ResolvedFamily(
                    BehaviorKernelAssembly.systemHead(familyRow, builtinFallback),
                    familyRow.version() == null ? null : String.valueOf(familyRow.version()),
                    SOURCE_FAMILY);
        }
        if (legacyHead != null) {
            String legacy = legacyHead.get();
            if (legacy != null && !legacy.isBlank()) {
                return new ResolvedFamily(legacy, null, SOURCE_LEGACY);
            }
        }
        return new ResolvedFamily(BehaviorKernelAssembly.systemHead(null, builtinFallback),
                null, SOURCE_BUILTIN);
    }

    /**
     * Resolve one face's head with that face's own governance gate value: an
     * open gate reads the published family, a closed gate performs no template
     * read at all and answers the legacy head or the built-in contract.
     */
    public ResolvedFamily resolveGated(VisionOutputSchema.Feature feature, String builtinFallback,
                                       String gateValue, Supplier<String> legacyHead) {
        boolean familyReadAllowed = BehaviorKernelAssembly.directivesEnabled(gateValue);
        return resolve(feature, builtinFallback, familyReadAllowed ? legacyHead : null,
                familyReadAllowed);
    }

    /**
     * Head for a face wired without this reader (a test seam): the legacy
     * directive route while its gate is open, else the built-in contract. No
     * version is ever reported, because no published family was read.
     */
    public static ResolvedFamily withoutReader(String gateValue, Supplier<String> legacyHead) {
        return new ResolvedFamily(legacyHead.get(), null,
                BehaviorKernelAssembly.directivesEnabled(gateValue) ? SOURCE_LEGACY
                        : SOURCE_BUILTIN);
    }

    private CoreGateway.PromptTemplateBrief readFamily(VisionOutputSchema.Feature feature) {
        try {
            return coreGateway.promptTemplateLatestByStatus(familyName(feature), VISION_DOMAIN,
                    PUBLISHED_STATUS);
        } catch (RuntimeException readFault) {
            log.warn("Vision prompt family read failed, keeping the built-in contract. feature={} reason={}",
                    feature.token(), readFault.getMessage());
            return null;
        }
    }

    /**
     * One resolved head: the text actually sent, the published version it came
     * from ({@code null} when no published family was involved), and the tier
     * that answered.
     */
    public record ResolvedFamily(String head, String promptVersion, String source) {

        /** True when the head is traceable to a published family version. */
        public boolean fromPublishedFamily() {
            return promptVersion != null;
        }
    }
}
