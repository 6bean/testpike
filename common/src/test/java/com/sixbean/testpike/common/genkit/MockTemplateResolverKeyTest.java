package com.sixbean.testpike.common.genkit;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Mock template refusals carry the localizable key and its positional values. */
class MockTemplateResolverKeyTest {

    private MockTemplateResolver resolver() {
        MockRequestContext request = new MockRequestContext(
                "GET", "/mocks/demo", Map.of(), Map.of(), Map.of(), null);
        return new MockTemplateResolver(request, new ArrayList<>());
    }

    @Test
    void unregisteredFunctionCarriesKeyAndAvailableNames() {
        ServiceException error = assertThrows(ServiceException.class,
                () -> resolver().render("{{mock.unknownFn(1)}}"));

        assertEquals("mock.template.function_unregistered", error.getMessageKey());
        assertEquals("unknownFn", error.getParams()[0]);
        assertTrue(String.valueOf(error.getParams()[1]).contains("pathVar"));
    }

    @Test
    void missingBodyPathQuotesCarriesKeyAndToken() {
        ServiceException error = assertThrows(ServiceException.class,
                () -> resolver().render("{{mock.body $.data.name}}"));

        assertEquals("mock.template.body_path_quotes_required", error.getMessageKey());
        assertEquals(1, error.getParams().length);
    }
}
