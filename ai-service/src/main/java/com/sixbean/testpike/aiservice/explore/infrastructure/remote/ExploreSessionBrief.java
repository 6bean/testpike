package com.sixbean.testpike.aiservice.explore.infrastructure.remote;


public record ExploreSessionBrief(
        Long id,
        Long projectId,
        String goalText,
        String startUrl,
        Integer status,
        Integer stepsUsed,
        Integer pagesVisited,
        Long costCents,
        String reportMd,
        Long createdBy,
        String budgetSnapshot,
        Long envId,
        String credRef,
        String loginStateName,
        String requestMethod,
        String requestEnvelope) {

    
    public static final int STATUS_RUNNING = 1;

    /** Parked for a clarification answer: the run gate must not skip it. */
    public static final int STATUS_AWAITING_ANSWER = 6;

    
    public ExploreSessionBrief(Long id, Long projectId, String goalText, String startUrl,
                               Integer status, Integer stepsUsed, Integer pagesVisited,
                               Long costCents, String reportMd, Long createdBy,
                               String budgetSnapshot, Long envId, String credRef) {
        this(id, projectId, goalText, startUrl, status, stepsUsed, pagesVisited,
                costCents, reportMd, createdBy, budgetSnapshot, envId, credRef,
                null, null, null);
    }

    
    public ExploreSessionBrief(Long id, Long projectId, String goalText, String startUrl,
                               Integer status, Integer stepsUsed, Integer pagesVisited,
                               Long costCents, String reportMd, Long createdBy,
                               String budgetSnapshot) {
        this(id, projectId, goalText, startUrl, status, stepsUsed, pagesVisited,
                costCents, reportMd, createdBy, budgetSnapshot, null, null, null, null, null);
    }

    
    public boolean isTerminal() {
        return status != null && status != STATUS_RUNNING && status != STATUS_AWAITING_ANSWER;
    }
}
