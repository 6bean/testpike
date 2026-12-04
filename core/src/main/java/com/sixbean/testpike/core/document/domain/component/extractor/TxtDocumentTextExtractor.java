package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.storage.DocumentFileTypes;
import com.sixbean.testpike.core.common.component.CsvRowReader;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Plain-text extractor: UTF-8 decode with the leading BOM stripped so the
 * chunker and extraction prompts never see U+FEFF. Text files are already
 * human-shaped markdown-adjacent content, so no structural conversion runs.
 */
@Component
public class TxtDocumentTextExtractor implements DocumentTextExtractor {

    @Override
    public String fileType() {
        return DocumentFileTypes.TYPE_TXT;
    }

    @Override
    public String extract(byte[] content) {
        return new String(CsvRowReader.stripBom(content), StandardCharsets.UTF_8);
    }
}
