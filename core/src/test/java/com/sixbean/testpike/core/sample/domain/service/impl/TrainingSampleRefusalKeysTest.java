package com.sixbean.testpike.core.sample.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.exception.ValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Changing the adoption flag of a sample that has already been cleaned up must
 * refuse with a stable message key plus the sample id, so the page can tell the
 * reader which row vanished and what to do next.
 */
class TrainingSampleRefusalKeysTest {

    private final NamedParameterJdbcTemplate named = mock(NamedParameterJdbcTemplate.class);
    private final TrainingSampleServiceImpl service = new TrainingSampleServiceImpl(named);

    @Test
    void missingSampleCarriesKeyAndItsId() {
        when(named.update(anyString(), any(SqlParameterSource.class))).thenReturn(0);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.updateAdoption(77L, 1));

        assertEquals("sample.adoption.sample_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{77L}, refusal.getParams());
    }

    @Test
    void unsupportedSampleTypeCarriesKeyAndTheRequestedValue() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> service.list(1L, "no_such_type", null, 1, 20, null, null));

        assertEquals("sample.type.unsupported", refusal.refusalKey().key());
        assertArrayEquals(new Object[]{"no_such_type"}, refusal.refusalKey().params());
    }

    @Test
    void unsupportedAdoptionStatusCarriesKeyAndTheRequestedValue() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> service.updateAdoption(7L, 2));

        assertEquals("sample.adoption.status_unsupported", refusal.refusalKey().key());
        assertArrayEquals(new Object[]{2}, refusal.refusalKey().params());
    }
}
