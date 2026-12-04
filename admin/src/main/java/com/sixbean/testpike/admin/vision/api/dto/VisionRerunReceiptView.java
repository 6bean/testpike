package com.sixbean.testpike.admin.vision.api.dto;

import java.util.Map;

/**
 * Answer to a re-run request. A face with an existing door answers with that
 * door token so the caller walks it; a face without one answers with the
 * reason key in user words. The receipt never carries a second run path.
 *
 * @param outcome    existing-door or refused
 * @param runId      ledger row the request was made for
 * @param feature    face token
 * @param targetType business object kind
 * @param targetId   business object id
 * @param door       door token of the existing re-run path, null when refused
 * @param reasonKey  reason key of a refusal, null when a door is named
 * @param params     values the door or the reason key refers to
 */
public record VisionRerunReceiptView(String outcome, long runId, String feature, String targetType,
                                     String targetId, String door, String reasonKey,
                                     Map<String, String> params) {
}
