package com.sixbean.testpike.core.behavior.api.dto;

import java.util.List;

/**
 * One page of golden annotation packs for a project .
 * Shape mirrors the bounded ledger listings (S-group worst-scale): the whole
 * filtered {@code total} travels with the window and {@code pageSize} carries
 * the clamped value actually applied, so an oversized request reads as a
 * clamp instead of a silent truncation.
 *
 * @param rows newest-version-first pack rows inside this window
 * @param total whole filtered row count across all pages
 * @param page one-based window index in force
 * @param pageSize applied window size after the bounded clamp
 */
public record GoldenPackPageView(List<GoldenPackSummary> rows, long total, int page, int pageSize) {
}
