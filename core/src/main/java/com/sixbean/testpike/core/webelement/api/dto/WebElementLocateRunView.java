package com.sixbean.testpike.core.webelement.api.dto;

/**
 * Answer of one locate-test dispatch: which element, which executor task and
 * which ledger tail the run lives on. The per-anchor outcome arrives later as
 * frames of that tail ({@code web-element-locate}) — the caller never waits
 * for the page to open inside the request.
 *
 * @param projectId     project the element belongs to (act was filed under it)
 * @param elementId     element whose anchors are being tried
 * @param execTaskId    executor task carrying the run
 * @param runToken      token of this run's tail (one run = one token = one tail)
 * @param pageUrl       page address the executor opens
 * @param anchorsTried  anchors handed over (after the per-request cap)
 * @param anchorsDropped anchors left untried because of the cap
 */
public record WebElementLocateRunView(Long projectId, long elementId, long execTaskId, String runToken,
                                      String pageUrl, int anchorsTried, int anchorsDropped) {
}
