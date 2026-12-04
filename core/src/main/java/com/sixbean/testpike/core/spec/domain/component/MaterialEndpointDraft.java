package com.sixbean.testpike.core.spec.domain.component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Mutable single-endpoint draft collected from request-material captures,
 * frozen into an {@link ApiEndpoint} by {@link MaterialEndpointAccumulator}.
 */
public final class MaterialEndpointDraft {

    public String method;
    public String path;
    public String title;
    public String requestContentType;
    public final Map<String, ApiParameter> parameters = new LinkedHashMap<>();
}
