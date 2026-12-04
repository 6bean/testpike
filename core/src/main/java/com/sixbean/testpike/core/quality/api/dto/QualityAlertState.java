package com.sixbean.testpike.core.quality.api.dto;

/**
 * Machine verdict of one quality alert row, decided against an existing
 * floor key or an existing qualification flag; never a new judgement rule.
 */
public enum QualityAlertState {
    /** The account meets the floor / every scored group is qualified. */
    OK,
    /** The account is below the floor or a scored group failed qualification. */
    BREACH,
    /** Not enough sample rows this month to say anything honest. */
    NO_DATA
}
