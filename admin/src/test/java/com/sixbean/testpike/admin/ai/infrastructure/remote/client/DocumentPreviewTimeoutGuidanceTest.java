package com.sixbean.testpike.admin.ai.infrastructure.remote.client;

import com.sixbean.testpike.common.client.RestClientInvoker;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guidance contract for the document preview timeout branch: when the preview
 * read outlives the internal read window the operator must see the cause (a
 * response timeout), the document under preview, the applied window and the
 * entry that retries - not the generic "downstream unreachable" sentence that
 * suggests the service is dead.
 */
class DocumentPreviewTimeoutGuidanceTest {

    @Test
    void rejectionNamesCauseDocumentWindowAndRetryEntry() {
        RestCoreDocumentClient client = new RestCoreDocumentClient("http://localhost:8083", 42);
        ServiceException rejection = client.previewTimeoutRejection(10877L);

        long window = RestClientInvoker.internalReadWindow().toSeconds();
        assertThat(window).isPositive();
        assertThat(rejection.getMessage())
                .contains("10877")
                .contains(String.valueOf(window))
                .contains("timed out")
                .contains("\"Preview\"");
        assertThat(rejection.getMessageKey()).isEqualTo("document.preview.timeout");
        assertThat(rejection.getParams()).containsExactly(10877L, window);
    }
}
