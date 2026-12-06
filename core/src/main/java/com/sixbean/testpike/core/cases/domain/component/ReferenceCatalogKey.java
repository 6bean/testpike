package com.sixbean.testpike.core.cases.domain.component;

/**
 * One catalog entry for plain-language reference auto-assembly: which
 * namespace family a key belongs to and its canonical spelling as stored
 * in the project catalog.
 *
 * @param family  reference namespace family (ENV / DATA / CRED)
 * @param spelling canonical key text (catalog spelling wins over the raw token)
 */
public record ReferenceCatalogKey(String family, String spelling) {
}
