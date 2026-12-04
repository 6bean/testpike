package com.sixbean.testpike.core.document.api.dto;

import java.util.List;

/**
 * A cross-document conflict card booked under one normalised requirement
 * title: the contributing document ids and exactly two clashing bound faces
 * (one per side of the clash). The channel only grows on joint set runs; a
 * clean roster keeps no key on any item, so single-document previews never
 * see this type at all.
 */
public record ExtractionConflictCard(String title, List<Long> documentIds,
                                     List<ExtractionConflictClash> clash,
                                     Long resolvedDocumentId) {

    /** Booking form before any human adoption: the resolved key stays null,
     *  so cards stored while the door did not exist read back unchanged and
     *  a pending card never pretends to be closed. */
    public ExtractionConflictCard(String title, List<Long> documentIds,
                                  List<ExtractionConflictClash> clash) {
        this(title, documentIds, clash, null);
    }
}
