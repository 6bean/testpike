package com.sixbean.testpike.admin.webelement.api.dto;

/**
 * One anchor row of a locate-test request as the editor holds it. The field
 * names follow the element ledger anchors verbatim (type, value, strength,
 * note) so the row the operator just edited travels to core untouched — no
 * reordering, no merging with the stored set.
 */
public record LocateTestAnchor(String type, String value, String strength, String note) {
}
