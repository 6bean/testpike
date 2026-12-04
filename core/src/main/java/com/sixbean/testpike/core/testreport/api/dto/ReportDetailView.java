package com.sixbean.testpike.core.testreport.api.dto;

import java.util.List;


public record ReportDetailView(long id, long projectId, Long planId, String planName, String title,
                               int rangeType, String rangeLabel, Scope scope, Results results,
                               DefectDist defectDist, List<GradeCount> byEvidenceGrade,
                               List<EnvVersion> envVersions,
                               Conclusion conclusion, String createdByName, String createdAt) {

    /**
     * One bucket of the evidence-grade disclosure over exactly the cases the
     * report counts (0..3 fixed axis, labels from the shared vocabulary).
     * <p>{@code grade} is the numeric axis the browser plane needs in order to
     * name the bucket from its own locale bundle; rows persisted before the axis
     * was published replay with {@code null} there and keep the stored wording,
     * so an old report still discloses honestly instead of guessing by position.
     */
    public record GradeCount(String label, int count, Integer grade) {
    }

    
    public record Scope(String planName, String rangeLabel, String targetVersion,
                        int caseTotal, int planCount) {
    }

    
    public record Results(int total, int notRun, int running, int passed, int failed, int skipped,
                          double passRate, int unstableSkipped) {
    }

    
    public record DefectDist(int total, int openCount, List<SeverityCount> bySeverity,
                             List<StatusCount> byStatus) {
    }

    
    public record SeverityCount(String label, int count) {
    }

    
    public record StatusCount(String label, int count) {
    }

    
    public record EnvVersion(String envName, String version, int batchCount, int passed, int failed) {
    }

    
    public record Conclusion(boolean pass, String summary) {
    }
}
