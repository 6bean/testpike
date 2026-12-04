package com.sixbean.testpike.core.tags.domain.service;

import com.sixbean.testpike.core.tags.api.dto.ComplianceFrameworkCoverage;

/**
 * Read column for reports and the quality dashboard: how the in-scope cases
 * spread over the shipped compliance framework entries.
 */
public interface ComplianceFrameworkCoverageService {

    /**
     * Coverage of one project.
     *
     * @param projectId owning project; business tags of the project never enter
     *                  the numbers, only framework entries shared by all projects;
     *                  {@code null} reads every project at once
     */
    ComplianceFrameworkCoverage coverage(Long projectId);
}
