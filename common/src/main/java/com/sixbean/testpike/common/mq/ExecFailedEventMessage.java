package com.sixbean.testpike.common.mq;

import com.sixbean.testpike.common.config.XLocaleResolver;

import java.util.List;

/**
 * Execution-failure event crossing the broker into the attribution chain.
 *
 * @param locale UI locale track carried with the event
 * The classification note is user-facing prose on
 * the execution report face, so it follows the originating
 * request locale instead of the raw error-detail language.
 * An absent/unsupported tag normalises to the Chinese
 * default, so legacy payloads keep today's behaviour.
 */
public record ExecFailedEventMessage(String eventType, Long caseId, Long projectId,
                                     Long operatorId, String action, String remark,
                                     Long assigneeId, List<Long> caseIds, Integer batchSize,
                                     Long occurredAt, Integer caseVersion,
                                     Long execTaskId, Integer execErrorType,
                                     String execErrorDetail, String execScreenshotKey,
                                     String locale) {

    /** The locale tag cannot ride as a Locale object; normalise the string. */
    public ExecFailedEventMessage {
        locale = XLocaleResolver.normalizeTag(locale);
    }

    /** Pre-locale wire payload: normalised Chinese default via the canonical door. */
    public ExecFailedEventMessage(String eventType, Long caseId, Long projectId,
                                  Long operatorId, String action, String remark,
                                  Long assigneeId, List<Long> caseIds, Integer batchSize,
                                  Long occurredAt, Integer caseVersion,
                                  Long execTaskId, Integer execErrorType,
                                  String execErrorDetail, String execScreenshotKey) {
        this(eventType, caseId, projectId, operatorId, action, remark, assigneeId,
                caseIds, batchSize, occurredAt, caseVersion, execTaskId, execErrorType,
                execErrorDetail, execScreenshotKey, null);
    }
}
