package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.storage.DocumentFileTypes;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Txt extractor: UTF-8 pass-through with the leading BOM stripped so the
 * chunker never carries U+FEFF into requirement extraction prompts.
 */
class TxtDocumentTextExtractorTest {

    private final TxtDocumentTextExtractor extractor = new TxtDocumentTextExtractor();

    @Test
    void fileTypeMatchesTheCatalogToken() {
        assertEquals(DocumentFileTypes.TYPE_TXT, extractor.fileType());
    }

    @Test
    void decodesUtf8AndStripsLeadingBom() {
        String text = "第一行\n第二行";
        assertEquals(text, extractor.extract(text.getBytes(StandardCharsets.UTF_8)));

        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[bom.length + body.length];
        System.arraycopy(bom, 0, withBom, 0, bom.length);
        System.arraycopy(body, 0, withBom, bom.length, body.length);
        assertEquals(text, extractor.extract(withBom));
    }
}
