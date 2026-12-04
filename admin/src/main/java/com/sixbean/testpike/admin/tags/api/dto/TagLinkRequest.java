package com.sixbean.testpike.admin.tags.api.dto;

import java.util.List;

/**
 * Tag association payload for the requirement-point and evaluation-set surfaces:
 * the owning project plus the full desired tag set for that owner. The save
 * replaces the whole set; an empty list clears it.
 */
public record TagLinkRequest(long projectId, List<Long> tagIds) {
}
