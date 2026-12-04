package com.sixbean.testpike.core.repair.api.dto;


public record RepairAnswerInput(Long caseId, String answer, Long operatorId) {
}
