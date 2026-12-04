package com.sixbean.testpike.aiservice.goldenreplay.domain.service;

import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenHeadReplayRequest;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenPipelineReplayRequest;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenReplayRequest;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenReplayResult;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenRouteReplayRequest;
import com.sixbean.testpike.aiservice.goldenreplay.api.dto.GoldenSelectionReplayRequest;

/**
 * Golden-set replay: run a domain's fixed sample pack through the two sides
 * of one comparison axis and land the drift verdict on the core ledger
 * (pre-release regression twin of the behavior-outcome scorecard).
 */
public interface GoldenReplayService {

    /**
     * Replays the domain's golden pack through both template versions and
     * records the resulting comparison on the core drift ledger.
     *
     * @throws com.sixbean.testpike.common.exception.ValidationException when the
     *         domain has no registered golden pack, the pack is empty, a
     *         template row is missing, or candidate equals control — every
     *         refusal happens before any model call (no burned tokens on a
     *         malformed comparison).
     */
    GoldenReplayResult replay(GoldenReplayRequest request);

    /**
 * Route axis : replays the family's released template through
 * two model routes so a planned model switch is measured against the
 * golden pack before it ships. Refuses identical routes before any call.
 */
    GoldenReplayResult replayRouteSwitch(GoldenRouteReplayRequest request);

    /**
 * Head axis : replays the family's released template on one
 * pinned model through the old (bare body) and the new (kernel-prefixed)
 * assembler head so an assembly-segment change is measured the same way.
 */
    GoldenReplayResult replayHeadSwitch(GoldenHeadReplayRequest request);

    /**
 * Pipeline axis : replays the domain's golden pack material through the
 * live extraction shape (released template behind the production kernel head
 * on the project's effective route) and lands the three-rate verdict on the
 * core ledger pinned to the replay-input fingerprint. Refusals (no released
 * row, no pack, no annotation titles) happen before any model call; an
 * unparsable model output is measured as zero produced items, never hidden.
 */
    GoldenReplayResult replayPipeline(GoldenPipelineReplayRequest request);

    /**
     * Selection axis: replays the shipped intent-selection golden pack through
     * two model routes on the project's own tool assembly, landing the drift
     * pairs plus the three selection rates (tool choice, argument shape,
     * silence honesty) on the core ledger. Refusals — identical routes, an
     * empty pack, a project with no assembled tool — all happen before any
     * model call.
     */
    GoldenReplayResult replaySelection(GoldenSelectionReplayRequest request);
}
