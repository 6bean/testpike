package com.sixbean.testpike.common.mq;

/**
 *
 * @param genSeq Generation sequence (restart fix 11-20): 0 for the first
 * run, +1 per retry/restart. The consumer dedup key carries
 * it — a legacy message without the field deserializes to
 * 0 (same behaviour as a first run). Without the suffix a
 * restart re-publish of the SAME taskId replayed the first
 * run's completion stamp, the fresh message was swallowed
 * as DUPLICATE and the queue row never left the queued state.
 * @param locale UI locale track carried with the message ( repay
 * The consumer binds it to the pooled listener
 * thread so generated titles, steps and summaries follow the
 * originating request language instead of the model's default.
 * An absent/unsupported tag normalises to the Chinese default,
 * so every legacy payload keeps today's behaviour byte-for-byte.
 */
public record AiGenMessage(long taskId, long projectId, long operatorId, int taskType,
                           String requirementText, Long requirementId, Long caseId, int genSeq,
                           String locale) {

    /** The locale tag cannot ride as a Locale object; normalise the string. */
    public AiGenMessage {
        locale = com.sixbean.testpike.common.config.XLocaleResolver.normalizeTag(locale);
    }

    /** Full sequence shape without a locale: Chinese default via the canonical door. */
    public AiGenMessage(long taskId, long projectId, long operatorId, int taskType,
                        String requirementText, Long requirementId, Long caseId, int genSeq) {
        this(taskId, projectId, operatorId, taskType, requirementText, requirementId, caseId,
                genSeq, null);
    }

    /** Legacy 7-arg shape = first generation (genSeq 0). Keeps every existing
     * publish call site compiling and byte-compatible on the wire. */
    public AiGenMessage(long taskId, long projectId, long operatorId, int taskType,
                        String requirementText, Long requirementId, Long caseId) {
        this(taskId, projectId, operatorId, taskType, requirementText, requirementId, caseId, 0, null);
    }
}
