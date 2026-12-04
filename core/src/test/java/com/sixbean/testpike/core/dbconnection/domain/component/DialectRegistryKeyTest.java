package com.sixbean.testpike.core.dbconnection.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Refusals of the dialect registry carry the localizable key and its positional values. */
class DialectRegistryKeyTest {

    private final DialectRegistry registry = new DialectRegistry();

    @Test
    void unsupportedDialectRefusalCarriesTheKeyAndSupportedLabels() {
        ServiceException error = assertThrows(ServiceException.class, () -> registry.require("oracle"));

        assertEquals("dbconnection.dialect.unsupported", error.getMessageKey());
        assertEquals(2, error.getParams().length);
        assertEquals("oracle", error.getParams()[0]);
        assertEquals("PostgreSQL、MySQL", error.getParams()[1]);
    }

    @Test
    void urlMismatchRefusalCarriesTheKeyAndPrefix() {
        ServiceException error = assertThrows(ServiceException.class,
                () -> registry.assertUrlMatches("pg", "jdbc:mysql://db-host:3306/appdb"));

        assertEquals("dbconnection.dialect.url_mismatch", error.getMessageKey());
        assertEquals("PostgreSQL", error.getParams()[0]);
        assertEquals("pg", error.getParams()[1]);
        assertEquals("jdbc:postgresql:", error.getParams()[2]);
    }
}
