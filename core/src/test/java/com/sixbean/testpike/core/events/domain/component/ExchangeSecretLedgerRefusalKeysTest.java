package com.sixbean.testpike.core.events.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.ConfigCipher;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A token that is not sealed must be refused with the dictionary key plus the
 * expected storage prefix.
 */
class ExchangeSecretLedgerRefusalKeysTest {

    @Test
    void plainTokenCarriesStableKey() {
        ExchangeSecretLedger ledger = new ExchangeSecretLedger(new ConfigCipher(""));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> ledger.unseal("plain-value"));

        assertEquals("events.secret.not_sealed", refusal.getMessageKey());
        Object[] params = refusal.getParams();
        assertEquals(1, params.length);
        assertEquals(ExchangeSecretLedger.SEAL_PREFIX, params[0]);
    }
}
