package com.sixbean.testpike.admin.apitest.api.dto;

import com.sixbean.testpike.admin.ai.api.dto.AiTaskEventView;

import java.util.List;

/**
 * Admin mirror of the core run tail page: one cursor window of the
 * tp_ai_task_event rows of a single API-test run. Rows reuse the shared
 * {@link AiTaskEventView} shape (same replay contract as the steps and
 * survey tails — no run-specific viewer model). Project ownership is
 * enforced here from the run row before the hop is served.
 */
public record ApiRunEventsPage(List<AiTaskEventView> events) {
}
