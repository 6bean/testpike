package com.sixbean.testpike.core.tags.api.dto;

import java.util.List;

/**
 * Tag link payload shared by every association surface (cases, requirement
 * points, evaluation sets): the owning project plus the full desired tag set.
 * <p>The save replaces the whole set for that owner; an empty list clears it.
 */
public record TagLinkInput(long projectId, List<Long> tagIds) {
}
