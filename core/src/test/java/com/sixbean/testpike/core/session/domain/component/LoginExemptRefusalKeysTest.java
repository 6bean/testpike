package com.sixbean.testpike.core.session.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Login exemption refusals must carry stable message keys so the declaration
 * page and the review dialog render them in the reader's language while the
 * backend sentence stays the fallback.
 */
class LoginExemptRefusalKeysTest {

    private final LoginExemptSupport support = new LoginExemptSupport(new ObjectMapper());

    private final LoginExemptReviewSupport review = new LoginExemptReviewSupport();

    @Test
    void unregisteredCredentialKeyCarriesStableKeyWithKeyName() {
        ServiceException refusal = support.credNotRegistered("vault_key_a");

        assertEquals("session.exempt.cred_not_registered", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"vault_key_a"}, refusal.getParams());
    }

    @Test
    void missingDeclarationCarriesStableKeyWithEnvironmentId() {
        ServiceException refusal = support.declarationMissing(42L);

        assertEquals("session.exempt.declaration_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{42L}, refusal.getParams());
    }

    @Test
    void formOutsideReviewScopeCarriesStableKeyWithForm() {
        ServiceException refusal = review.formOutOfReviewScope("captcha");

        assertEquals("session.exempt.review_form_out_of_scope", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"captcha"}, refusal.getParams());
    }

    @Test
    void unsupportedReviewSignalCarriesStableKeyWithSignal() {
        ServiceException refusal = review.signalUnsupported("noise");

        assertEquals("session.exempt.review_signal_unsupported", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"noise"}, refusal.getParams());
    }
}
