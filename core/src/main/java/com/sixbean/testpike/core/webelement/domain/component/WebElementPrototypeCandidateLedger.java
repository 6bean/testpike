package com.sixbean.testpike.core.webelement.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.webelement.PrototypeControl;
import com.sixbean.testpike.common.webelement.PrototypeControlExtractor;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.document.api.dto.LinkedImageView;
import com.sixbean.testpike.core.document.domain.service.DocumentImageLinkService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Save-side hook: prototype-card controls enter the page element library
 * (multimodal picture chain, piece B1b). The stage-2 reference rules make
 * the model cite the picture a step was drafted from (a source-picture
 * token with the asset id, written inside the step description); when such
 * a script saves, every control that cited summary card names must show up
 * in the library as a CANDIDATE row,
 * so the human approval panel and the later trial-anchor promotion can see
 * what came from a picture and never from a live page.
 * <p>Page attribution is honest by construction: the picture asset itself
 * carries no page url (the ledger page-key door only accepts real http(s)
 * urls), so registration rides the AI save door — the one point where the
 * cited card and the script's resolvable goto page exist together, the same
 * door shape as {@link WebElementGeneratedCandidateLedger} (WE batch piece
 * D precedent: the generation loop stays read-only, the ledger write lives
 * at the save).
 * <p>Single-source discipline (R40): controls are parsed by the shared
 * {@link PrototypeControlExtractor}, ingestion rides
 * {@link WebElementSurveyCollector#survey} (anchor-identity idempotent
 * upsert: replay writes nothing, confirmed/stale rows stay, retired rows
 * never resurrect), and card text comes from the one picture-link read
 * service. There is no second parser and no second INSERT path.
 * <p>Evidence note shape asserted by the door: ORIGIN_NOTE +
 * " source=prototype imageId=&lt;id&gt; para=&lt;chunk:linkRow | heading:card&gt;"
 * — the chunk link is the effective picture↔chapter row, the heading is the
 * honest fallback when no link took effect.
 * <p>Three doors into the ledger (booking determinism): the explicit
 * citation token, the identifier fallback — a step repeating a linked
 * card's control identifier verbatim books that card even when the model
 * dropped the citation wording — and the requirement-linked door, which
 * books every card the case's own requirement anchors link to without
 * needing any step-side wording at all, so the candidate plane never
 * depends on phrasing. Only effective 'linked' cards take the fallback and
 * the requirement door; a script without a resolvable page books nothing
 * (an unattributed candidate would be a guess, not provenance).
 * <p>Row-level provenance: every booked row also carries the machine-readable
 * evidence stamp {source: prototype, imageId, para} on the ledger evidence
 * column (the ablation panel and the approval list count prototype-sourced
 * candidates there). The stamp lands once — a row already marked
 * prototype-sourced keeps its original first-booking imageId, and replayed
 * saves write zero rows (R28 no fake change timestamps).
 * <p>Fail-soft contract: registration is a soft signal — any read, parse or
 * ledger failure is one WARN line and NEVER blocks the save door.
 */
@Component
public class WebElementPrototypeCandidateLedger {

    private static final Logger log =
            LoggerFactory.getLogger(WebElementPrototypeCandidateLedger.class);

    /** Evidence-note origin for save-door picture registrations. */
    public static final String ORIGIN_NOTE = "原型图控件自动登记";

    /** Card citation the reference rules mandate inside a step description. */
    private static final Pattern CARD_CITATION = Pattern.compile("来源\\s*图#\\s*(\\d+)");

    /** Hot config key for the per-requirement card cap (mirrors the stage-2
     * bridge reading the same key — one knob, two consumers). */
    static final String KEY_TOP_K = "ai.gen.prototype-images.top-k";
    static final int DEFAULT_TOP_K = 3;

    private final WebElementSurveyCollector collector;
    private final DocumentImageLinkService linkService;
    private final ObjectMapper mapper;
    private final NamedParameterJdbcTemplate jdbc;
    private final ConfigService configService;

    public WebElementPrototypeCandidateLedger(WebElementSurveyCollector collector,
                                              DocumentImageLinkService linkService,
                                              ObjectMapper mapper,
                                              NamedParameterJdbcTemplate jdbc,
                                              ConfigService configService) {
        this.collector = collector;
        this.linkService = linkService;
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.configService = configService;
    }

    /**
     * Register the controls of every cited prototype card onto the pages of
     * one saved action document (see class javadoc for the door shape and
     * the fail-soft contract).
     */
    public void recordPrototypeCitations(long projectId, String actionJson) {
        if (actionJson == null || actionJson.isBlank()) {
            return;
        }
        try {
            JsonNode root = mapper.readTree(actionJson);
            Map<String, List<JsonNode>> pages =
                    WebElementInlineAnchorWalk.walk(root).byPage();
            LinkedHashMap<String, LinkedHashSet<Long>> citedByPage = citedImagesByPage(pages);
            bookIdentifierRepeats(projectId, pages, citedByPage);
            if (citedByPage.isEmpty()) {
                return;
            }
            Map<Long, LinkedImageView> cards = new LinkedHashMap<>();
            linkService.cardsByIds(new ArrayList<>(allCited(citedByPage)))
                    .forEach(card -> cards.put(card.imageId(), card));
            for (Map.Entry<String, LinkedHashSet<Long>> page : citedByPage.entrySet()) {
                for (Long imageId : page.getValue()) {
                    LinkedImageView card = cards.get(imageId);
                    if (card == null) {
                        continue; // stale citation: fewer rows, never a guess
                    }
                    registerCard(projectId, page.getKey(), card);
                }
            }
        } catch (Exception soft) {
            log.warn("prototype candidate registration skipped (save never "
                    + "blocked) projectId={}: {}", projectId, soft.toString());
        }
    }

    /**
     * Requirement-linked booking door (deterministic candidate plane, the
     * third door of the class javadoc): every picture card the case's own
     * requirement anchors effectively link to books its controls onto the
     * saved script's resolvable page — no citation token and no verbatim
     * identifier echo required. The library therefore never depends on
     * model-side wording (the ablation window proved an injected digest can
     * still produce zero echoed citations). Cards the wording-driven doors
     * already booked are skipped, and a script without any goto of either
     * dialect (a real http(s) target.url or a step-level environment
     * placeholder) books nothing rather than parking candidates under a
     * guessed page — a placeholder page keys onto its verbatim template
     * text, the same deterministic identity the run time resolves.
     */
    public void recordRequirementLinkedCards(long projectId,
                                            List<Long> requirementIds,
                                            String actionJson) {
        if (requirementIds == null || requirementIds.isEmpty()
                || actionJson == null || actionJson.isBlank()) {
            // Silent zero was the ablation blind spot: naming which input
            // side is empty turns every future window into a booked fact.
            log.info("requirement-linked prototype booking idle projectId={}"
                            + " requirementIds={} actionJson={}",
                    projectId,
                    requirementIds == null ? 0 : requirementIds.size(),
                    actionJson == null || actionJson.isBlank() ? "missing" : "present");
            return;
        }
        try {
            JsonNode root = mapper.readTree(actionJson);
            WebElementAnchorWalkResult walked = WebElementInlineAnchorWalk.walk(root);
            Map<String, List<JsonNode>> pages = walked.byPage();
            String page = pages.isEmpty()
                    ? WebElementInlineAnchorWalk.firstGotoUrl(root)
                    : pages.keySet().iterator().next();
            if (page == null) {
                // Generated-chain production shape: the goto lives at the
                // step level as an environment placeholder without a
                // scheme. The verbatim template text is a deterministic
                // page identity (same placeholder folds onto the same
                // rows), so the booking door keeps its candidate plane
                // instead of idling on every generated case.
                page = WebElementInlineAnchorWalk.firstGotoTargetVerbatim(root);
            }
            if (page == null) {
                // honest: no goto navigation of any shape, no booking
                // (named, never silent)
                log.info("requirement-linked prototype booking idle projectId={}"
                                + " requirements={} — no goto url in any dialect"
                                + " (target.url http(s) or step-level template)",
                        projectId, requirementIds.size());
                return;
            }
            LinkedHashMap<String, LinkedHashSet<Long>> bookedByPage =
                    citedImagesByPage(pages);
            bookIdentifierRepeats(projectId, pages, bookedByPage);
            LinkedHashSet<Long> alreadyBooked = new LinkedHashSet<>();
            bookedByPage.values().forEach(alreadyBooked::addAll);
            // Identifier/citation matches computed here must be booked by
            // THIS door too: the link-side re-fire is often the only pass a
            // generated case ever gets (the save door ran before the link
            // row existed), so skipping these as "already booked" booked
            // zero candidates in the link-door test. The survey upsert is
            // idempotent, so a later save-door pass adds nothing.
            for (LinkedImageView card : linkService.cardsByIds(new ArrayList<>(alreadyBooked))) {
                registerCard(projectId, page, card);
            }
            int topK = requirementCardCap();
            int digestCards = 0;
            int newlyBooked = 0;
            for (Long requirementId : requirementIds) {
                if (requirementId == null) {
                    continue;
                }
                for (LinkedImageView card
                        : linkService.digestsByRequirementAnchors(requirementId, topK)) {
                    digestCards++;
                    if (alreadyBooked.add(card.imageId())) {
                        registerCard(projectId, page, card);
                        newlyBooked++;
                    }
                }
            }
            // Counter triple (page/cards/booked) on every pass: the ablation
            // windows need to tell an empty link plane from an empty
            // extraction without re-running the door blind.
            log.info("requirement-linked prototype booking projectId={} page={}"
                            + " digestCards={} newlyBooked={}",
                    projectId, page, digestCards, newlyBooked);
        } catch (Exception soft) {
            log.warn("requirement-linked prototype booking skipped (save never "
                    + "blocked) projectId={}: {}", projectId, soft.toString());
        }
    }

    /** Cap read from the hot key (clamp 1..10 mirrors the stage-2 bridge). */
    private int requirementCardCap() {
        int cap = DEFAULT_TOP_K;
        try {
            cap = Integer.parseInt(
                    configService.getValue(KEY_TOP_K, String.valueOf(DEFAULT_TOP_K)).trim());
        } catch (RuntimeException malformed) {
            cap = DEFAULT_TOP_K;
        }
        return Math.min(10, Math.max(1, cap));
    }

    /** Cited asset ids per page, document order preserved. */
    private LinkedHashMap<String, LinkedHashSet<Long>> citedImagesByPage(
            Map<String, List<JsonNode>> pages) {
        LinkedHashMap<String, LinkedHashSet<Long>> citedByPage = new LinkedHashMap<>();
        for (Map.Entry<String, List<JsonNode>> page : pages.entrySet()) {
            LinkedHashSet<Long> ids = new LinkedHashSet<>();
            for (JsonNode step : page.getValue()) {
                Matcher citation = CARD_CITATION.matcher(step.path("description").asText(""));
                while (citation.find()) {
                    try {
                        ids.add(Long.parseLong(citation.group(1)));
                    } catch (NumberFormatException malformed) {
                        // a citation tail too large to be an id is prose, not provenance
                    }
                }
            }
            if (!ids.isEmpty()) {
                citedByPage.put(page.getKey(), ids);
            }
        }
        return citedByPage;
    }

    /**
     * Identifier fallback (booking determinism): pages whose steps echo
     * no citation token are matched against the project's effective
     * linked cards — a verbatim control identifier in the step JSON
     * (selector or description) books that card under the step's page.
     * Word-boundary matching keeps `login` from hitting `loginUsername`;
     * a card already cited on the page is skipped; an identifier-free
     * page books nothing.
     */
    private void bookIdentifierRepeats(long projectId,
                                       Map<String, List<JsonNode>> pages,
                                       LinkedHashMap<String, LinkedHashSet<Long>> citedByPage) {
        LinkedHashMap<String, String> uncitedTextByPage = new LinkedHashMap<>();
        for (Map.Entry<String, List<JsonNode>> page : pages.entrySet()) {
            StringBuilder text = new StringBuilder();
            for (JsonNode step : page.getValue()) {
                String stepText = step.toString();
                if (!CARD_CITATION.matcher(stepText).find()) {
                    text.append(stepText).append('\n');
                }
            }
            if (text.length() > 0) {
                uncitedTextByPage.put(page.getKey(), text.toString());
            }
        }
        if (uncitedTextByPage.isEmpty()) {
            return;
        }
        for (LinkedImageView card : linkService.linkedCardsByProject(projectId)) {
            List<String> identifiers = PrototypeControlExtractor.identifiers(card.summary());
            if (identifiers.isEmpty()) {
                continue;
            }
            for (Map.Entry<String, String> silent : uncitedTextByPage.entrySet()) {
                if (citedByPage.getOrDefault(silent.getKey(), new LinkedHashSet<>())
                        .contains(card.imageId())) {
                    continue;
                }
                if (repeatsAnyIdentifier(silent.getValue(), identifiers)) {
                    citedByPage.computeIfAbsent(silent.getKey(),
                            k -> new LinkedHashSet<>()).add(card.imageId());
                }
            }
        }
    }

    private static boolean repeatsAnyIdentifier(String stepText, List<String> identifiers) {
        for (String identifier : identifiers) {
            if (identifier == null || identifier.isBlank()) {
                continue;
            }
            if (Pattern.compile("\\b" + Pattern.quote(identifier) + "\\b")
                    .matcher(stepText).find()) {
                return true;
            }
        }
        return false;
    }

    private static List<Long> allCited(Map<String, LinkedHashSet<Long>> citedByPage) {
        LinkedHashSet<Long> union = new LinkedHashSet<>();
        citedByPage.values().forEach(union::addAll);
        return new ArrayList<>(union);
    }

    /** One card's controls as one candidate pool under the citing step's page. */
    private void registerCard(long projectId, String pageUrl, LinkedImageView card) {
        List<PrototypeControl> controls = PrototypeControlExtractor.extract(card.summary());
        if (controls.isEmpty()) {
            return;
        }
        ArrayNode candidates = JsonNodeFactory.instance.arrayNode();
        for (PrototypeControl control : controls) {
            boolean named = control.displayName() != null && !control.displayName().isBlank();
            ObjectNode item = candidates.addObject();
            item.put("name", named ? control.displayName() : control.identifier());
            ObjectNode target = item.putObject("target");
            target.put("css", "#" + control.identifier());
            if (named) {
                target.put("text", control.displayName());
            }
        }
        ObjectNode pool = JsonNodeFactory.instance.objectNode();
        pool.set("candidates", candidates);
        List<WebElementSurveyCollector.ItemOutcome> outcomes = collector.survey(
                projectId, pageUrl, pool.toString(), null,
                ORIGIN_NOTE + " source=prototype imageId=" + card.imageId()
                        + " para=" + paraOf(card));
        stampPrototypeEvidence(outcomes, card);
    }

    /**
     * Machine-readable row provenance on the ledger evidence column (the
     * ablation panel counts evidence-&gt;&gt;'source' = prototype; the approval
     * fold reads the same stamp). Lands once: candidate rows never already
     * marked prototype-sourced are merged, confirmed/stale/retired rows are
     * never rewritten, and a replay whose rows already carry the stamp
     * writes zero rows — the save door never fakes an updated_at bump.
     */
    private void stampPrototypeEvidence(List<WebElementSurveyCollector.ItemOutcome> outcomes,
                                        LinkedImageView card) {
        List<Long> elementIds = new ArrayList<>();
        for (WebElementSurveyCollector.ItemOutcome outcome : outcomes) {
            if (outcome.elementId() != null) {
                elementIds.add(outcome.elementId());
            }
        }
        if (elementIds.isEmpty()) {
            return;
        }
        ObjectNode evidence = mapper.createObjectNode();
        evidence.put("source", "prototype");
        evidence.put("imageId", card.imageId());
        evidence.put("para", paraOf(card));
        int stamped = jdbc.update(
                "UPDATE tp_web_element SET evidence = COALESCE(evidence, '{}'::jsonb)"
                        + " || CAST(:evidence AS jsonb), updated_at = now()"
                        + " WHERE id IN (:ids) AND state = 0"
                        + "   AND (evidence IS NULL OR evidence ->> 'source'"
                        + "       IS DISTINCT FROM 'prototype')",
                new MapSqlParameterSource("ids", elementIds)
                        .addValue("evidence", evidence.toString()));
        if (stamped == 0 && log.isDebugEnabled()) {
            log.debug("prototype evidence stamp already present, imageId={}", card.imageId());
        }
    }

    /** The effective link chunk when one exists, else the card heading. */
    private static String paraOf(LinkedImageView card) {
        if (card.chunkId() > 0) {
            return "chunk:" + card.chunkId();
        }
        return "heading:" + (card.anchorHeading() == null || card.anchorHeading().isBlank()
                ? "unknown" : card.anchorHeading());
    }
}
