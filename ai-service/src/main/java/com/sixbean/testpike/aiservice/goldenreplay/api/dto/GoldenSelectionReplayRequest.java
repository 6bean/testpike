package com.sixbean.testpike.aiservice.goldenreplay.api.dto;

/**
 * Selection-axis replay request: the shipped intent-selection golden pack is
 * replayed through two model routes so a planned model switch is measured on
 * tool choice, argument shape and silence honesty before it ships. The pack
 * and the tool assembly stay the control variable — both sides receive the
 * same tools and the same instruction, only the model differs.
 *
 * @param controlModel   current model route (control side)
 * @param candidateModel model route entering evaluation (candidate side); must
 *                       differ from the control or the comparison is refused
 * @param projectId      project whose tool assembly and route scope the replay
 *                       (billing/notice scoping)
 */
public record GoldenSelectionReplayRequest(
        String controlModel,
        String candidateModel,
        Long projectId) {
}
