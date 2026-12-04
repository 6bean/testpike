package com.sixbean.testpike.core.document.domain.component.extractor;

import java.io.IOException;

/**
 * Strategy contract for turning uploaded document bytes into markdown text
 * One implementation per file type; the registry collects them, so
 * the service layer carries no per-format branching.
 */
public interface DocumentTextExtractor {

    /** Canonical file type this extractor consumes (see DocumentFileTypes). */
    String fileType();

    /** Markdown text for the given bytes. */
    String extract(byte[] content) throws IOException;
}
