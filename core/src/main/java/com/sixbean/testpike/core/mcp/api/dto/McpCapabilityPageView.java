package com.sixbean.testpike.core.mcp.api.dto;

import java.util.List;

/**
 * One page of capability registry rows plus the counters the discovery face renders.
 *
 * @param list     rows in registry order
 * @param total    rows matching the same filters across all pages
 * @param page     one-based page number the rows belong to
 * @param pageSize page size the rows were drawn with
 */
public record McpCapabilityPageView(List<McpCapabilityView> list, long total, int page, int pageSize) {
}
