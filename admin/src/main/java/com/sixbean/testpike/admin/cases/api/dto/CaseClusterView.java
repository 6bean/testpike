package com.sixbean.testpike.admin.cases.api.dto;

import java.util.List;


/**
 * A group of near-duplicate cases in the review queue. The representative is
 * always the earliest member (first seen), so the row the reviewer sees stays
 * stable between reloads.
 */
public record CaseClusterView(CaseClusterMember representative, List<CaseClusterMember> members,
                              int size) {
}
