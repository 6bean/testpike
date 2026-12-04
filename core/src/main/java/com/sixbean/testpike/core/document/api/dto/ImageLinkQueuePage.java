package com.sixbean.testpike.core.document.api.dto;

import java.util.List;

/**
 * One page of the confirmation queue together with the full row count, so
 * the page widget shows real totals at worst-case scale (hundreds of
 * candidates per document) instead of a truncated mystery list.
 */
public record ImageLinkQueuePage(List<ImageLinkQueueRow> items, long total, int page, int size) {
}
