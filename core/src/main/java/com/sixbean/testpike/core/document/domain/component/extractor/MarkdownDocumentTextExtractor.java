package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.storage.DocumentFileTypes;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Markdown / plain text pass-through — UTF-8 decode, unchanged from the
 * previous inline branch of the service (byte-for-byte regression guard).
 */
@Component
public class MarkdownDocumentTextExtractor implements DocumentTextExtractor {

    @Override
    public String fileType() {
        return DocumentFileTypes.TYPE_MARKDOWN;
    }

    @Override
    public String extract(byte[] content) {
        return new String(content, StandardCharsets.UTF_8);
    }
}
