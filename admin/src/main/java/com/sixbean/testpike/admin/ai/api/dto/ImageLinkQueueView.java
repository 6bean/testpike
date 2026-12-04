package com.sixbean.testpike.admin.ai.api.dto;

import java.util.List;

/**
 * One page of the picture-text confirmation queue with the full row count, so
 * the widget shows real totals at worst-case scale (hundreds of candidates per
 * document) instead of a truncated list. Mirrors the core page shape verbatim.
 *
 * @param items page rows (confidence-descending inside the requested status)
 * @param total total rows for this document + status filter
 * @param page  one-based page index echoed back
 * @param size  page size echoed back
 */
public record ImageLinkQueueView(List<ImageLinkQueueRowView> items, long total,
                                 int page, int size) {
}
