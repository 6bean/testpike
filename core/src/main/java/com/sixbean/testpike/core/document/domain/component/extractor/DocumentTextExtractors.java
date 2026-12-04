package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registry dispatching document text extraction by canonical file type
 * Spring collects every DocumentTextExtractor component; an
 * unregistered type is refused honestly instead of silently degrading to
 * a UTF-8 read of binary bytes.
 */
@Component
public class DocumentTextExtractors {

    private final Map<String, DocumentTextExtractor> byType = new LinkedHashMap<>();

    public DocumentTextExtractors(List<DocumentTextExtractor> extractors) {
        for (DocumentTextExtractor extractor : extractors) {
            byType.put(extractor.fileType(), extractor);
        }
    }

    public boolean supports(String fileType) {
        return byType.containsKey(fileType);
    }

    public String extract(String fileType, byte[] content) throws IOException {
        DocumentTextExtractor extractor = byType.get(fileType);
        if (extractor == null) {
            throw new ServiceException("该文件类型尚未接入解析通道：" + fileType
                    + "，请改用 pdf / markdown / docx 上传，入口=「需求提取」页「上传文档」按钮",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("document.extract.unsupported_type", fileType);
        }
        return extractor.extract(content);
    }
}
