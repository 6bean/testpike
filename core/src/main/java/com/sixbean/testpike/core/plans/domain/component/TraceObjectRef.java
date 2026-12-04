package com.sixbean.testpike.core.plans.domain.component;

/**
 * One node of the traceability graph a change is announced on.
 *
 * {@code objectType} uses the same bus tokens as the linkage registry
 * ({@code case}, {@code requirement}, {@code api_spec}, ...), so a caller can
 * hand the selector whatever a diff or a save produced without a translation
 * layer; {@code key} is the stable dedup form used while walking.
 */
public record TraceObjectRef(String objectType, long objectId) {

    public String key() {
        return objectType + "#" + objectId;
    }
}
