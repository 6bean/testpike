package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.storage.DocumentFileTypes;
import com.sixbean.testpike.core.common.component.CsvRowReader;
import com.sixbean.testpike.core.document.domain.component.MarkdownGfmTable;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Csv extractor: rows are parsed with the shared RFC4180 reader (same
 * single source as the perf dataset channel, R40) and rendered as one GFM
 * pipe table through the shared table renderer (the office converters'
 * single source), so table-atomic chunking recognizes the header separator
 * row and every requirement point keeps its chunk anchor. Degenerate inputs
 * are refused honestly with the document-chain entrance named instead of
 * silently producing an empty document.
 */
@Component
public class CsvDocumentTextExtractor implements DocumentTextExtractor {

    /** Entrance guidance kept per-domain; the shared reader never copies it. */
    private static final String DOC_CHAIN_QUOTE_GUIDE =
            "（单元格内的引号写成两个双引号；入口：「需求提取」页「上传文档」按钮）";

    @Override
    public String fileType() {
        return DocumentFileTypes.TYPE_CSV;
    }

    @Override
    public String extract(byte[] content) {
        byte[] body = CsvRowReader.stripBom(content);
        if (body == null || body.length == 0) {
            throw CsvExtractionRefusals.emptyContent();
        }
        List<List<String>> rows = CsvRowReader.read(
                new String(body, StandardCharsets.UTF_8), DOC_CHAIN_QUOTE_GUIDE);
        if (rows.isEmpty()) {
            throw CsvExtractionRefusals.emptyContent();
        }
        if (rows.size() == 1) {
            throw CsvExtractionRefusals.headerOnly();
        }
        return MarkdownGfmTable.render(rows);
    }
}
