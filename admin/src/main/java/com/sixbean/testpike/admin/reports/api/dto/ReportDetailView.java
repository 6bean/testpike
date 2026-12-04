package com.sixbean.testpike.admin.reports.api.dto;

import java.util.List;


public record ReportDetailView(long id, long projectId, Long planId, String planName, String title,
                               int rangeType, String rangeLabel, Scope scope, Results results,
                               DefectDist defectDist, List<GradeCount> byEvidenceGrade,
                               List<EnvVersion> envVersions,
                               Conclusion conclusion, String createdByName, String createdAt) {

    /**
     * Mirrors the core grade-disclosure bucket (shared 0..3 evidence axis).
     * The numeric axis lets the browser plane name the bucket from its own
     * locale bundle; older persisted rows replay it as null and keep the
     * server-side wording instead of guessing by position.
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
