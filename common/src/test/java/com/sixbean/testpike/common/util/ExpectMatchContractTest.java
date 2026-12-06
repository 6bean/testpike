package com.sixbean.testpike.common.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The written match-type vocabulary: canonical values pass through, synonyms
 * fold onto the canonical form, and values outside the contract stay rejected
 * so no assertion silently changes its meaning.
 */
class ExpectMatchContractTest {

    @Test
    void canonicalValuesPassThrough() {
        for (String canonical : ExpectMatchContract.MATCH_TYPES) {
            assertEquals(canonical, ExpectMatchContract.canonicalMatchType(canonical));
            assertEquals(canonical, ExpectMatchContract.canonicalMatchType(" " + canonical + " "));
        }
    }

    @Test
    void synonymsFoldOntoCanonicalForm() {
        assertEquals("exact", ExpectMatchContract.canonicalMatchType("equals"));
        assertEquals("exact", ExpectMatchContract.canonicalMatchType("EQ"));
        assertEquals("exact", ExpectMatchContract.canonicalMatchType("=="));
        assertEquals("contains", ExpectMatchContract.canonicalMatchType("includes"));
        assertEquals("regex", ExpectMatchContract.canonicalMatchType("regexp"));
        assertEquals("range", ExpectMatchContract.canonicalMatchType("between"));
    }

    @Test
    void unknownValuesHaveNoCanonicalForm() {
        assertNull(ExpectMatchContract.canonicalMatchType("fuzzy"));
        assertNull(ExpectMatchContract.canonicalMatchType(""));
        assertNull(ExpectMatchContract.canonicalMatchType(null));
    }

    @Test
    void absenceFamilyRecognisedCaseInsensitively() {
        assertTrue(ExpectMatchContract.isAbsenceType("absent"));
        assertTrue(ExpectMatchContract.isAbsenceType("Not_Exist"));
        assertTrue(ExpectMatchContract.isAbsenceType(" notExists "));
        assertTrue(ExpectMatchContract.isAbsenceType("missing"));
        assertFalse(ExpectMatchContract.isAbsenceType("exact"));
        assertFalse(ExpectMatchContract.isAbsenceType(""));
        assertFalse(ExpectMatchContract.isAbsenceType(null));
    }

    @Test
    void absenceFamilyIsNeverCanonical() {
        for (String negative : new String[]{"absent", "notExists", "missing"}) {
            assertNull(ExpectMatchContract.canonicalMatchType(negative),
                    "absence is expressed by state, not a match type");
        }
    }
}
