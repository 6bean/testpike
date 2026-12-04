package com.sixbean.testpike.core.session.domain.component;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Single write exit for the captured-entry rows that ride into one ledger
 * registration (cookie sets and storage states are stored as a JSON array of
 * rows). Kept behind an interface so the failure branch of the ledger write
 * has a testable seam without inheriting from a serializer.
 */
@FunctionalInterface
public interface RowJsonWriter {

    String write(List<Map<String, Object>> rows) throws IOException;
}
