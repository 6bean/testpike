package com.sixbean.testpike.core.credential.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.credential.domain.service.CredentialService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * A dispatch that still holds an unresolved credential reference must carry the
 * dictionary key so the refusal renders in the reader's language.
 */
class CredPlaceholderInjectorRefusalKeysTest {

    @Test
    void leftoverReferenceCarriesStableKey() {
        CredPlaceholderInjector injector = new CredPlaceholderInjector(mock(CredentialService.class));
        List<Map<String, Object>> steps = List.of(Map.of("value", "{{CRED:api_token}}"));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> injector.assertNoLeftover(steps));

        assertEquals("credential.placeholder.leftover_reference", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }
}
