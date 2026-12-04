package com.sixbean.testpike.core.apitest.api.dto;

import com.sixbean.testpike.core.events.api.dto.TaskEventRow;

import java.util.List;

/**
 * One cursor window of the API-test run tail (tp_ai_task_event rows of one
 * run). Rows reuse the shared {@link TaskEventRow} shape — the same cursor
 * replay contract as every other process tail, so no run-specific viewer
 * model is introduced. The owning project is resolved by the admin bridge
 * from the run row before any event reaches the browser.
 */
public record ApiRunEventsPage(List<TaskEventRow> events) {
}
