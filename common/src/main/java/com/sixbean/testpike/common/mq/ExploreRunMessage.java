package com.sixbean.testpike.common.mq;

import com.sixbean.testpike.common.config.XLocaleResolver;

/**
 * Explore-run request crossing the MQ boundary: the survey/explore door
 * books the session and publishes this identity-only message; the
 * ai-service consumer narrates the run tail and the exploration prose.
 *
 * @param sessionId explore session the run belongs to
 * @param projectId project segment (H1 isolation carried through the run)
 * @param operatorId acting user (audited at the duplicate-drop door)
 * @param locale UI locale track of the originating request (X-Locale of
 * the entry call, normalised to en-US / zh-CN at construction) — the run
 * tail narration and exploration prose follow it, since an HTTP header
 * physically stops at the broker (same posture as AiChatRunMessage)
 */
public record ExploreRunMessage(long sessionId, long projectId, long operatorId,
                                String locale) {

    /** The locale tag cannot ride as a Locale object; normalise the string. */
    public ExploreRunMessage {
        locale = XLocaleResolver.normalizeTag(locale);
    }

    /** Pre-locale wire payload: normalised Chinese default via the canonical door. */
    public ExploreRunMessage(long sessionId, long projectId, long operatorId) {
        this(sessionId, projectId, operatorId, null);
    }
}
