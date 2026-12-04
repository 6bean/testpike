package com.sixbean.testpike.aiservice.vision.api.dto;

/**
 * Request to book one vision run. The target type may be omitted, in which case
 * the face's registered target type applies.
 *
 * @param feature       vision face token
 * @param targetType    business object kind, optional
 * @param targetId      business object id
 * @param inputDigest   digest of the input material
 * @param promptVersion prompt template version
 * @param model         model name the caller routed to
 */
public record VisionRunOpenRequest(String feature, String targetType, String targetId,
                                   String inputDigest, String promptVersion, String model) {
}
