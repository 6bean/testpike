package com.sixbean.testpike.admin.webelement.api.dto;

import java.util.List;

/**
 * Request of one locate-test dispatch from the page element dialog: which
 * element, which page address, the anchors the editor currently shows (null
 * means "use the stored anchors") and the login state name to drive the page
 * with. Credential material never travels here — only the ledger name.
 *
 * @param elementId      registered element whose anchors are tried
 * @param pageUrl        page address the executor opens
 * @param anchors        anchors as edited; null defers to the stored set
 * @param loginStateName login state ledger name, blank for an anonymous run
 */
public record TriggerLocateTestRequest(long elementId, String pageUrl,
                                       List<LocateTestAnchor> anchors, String loginStateName) {
}
