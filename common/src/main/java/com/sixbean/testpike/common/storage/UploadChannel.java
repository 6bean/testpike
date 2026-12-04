package com.sixbean.testpike.common.storage;

/**
 * Closed set of upload channels in the product (one row per user-facing upload
 * entry point). Every controller endpoint that accepts a MultipartFile must be
 * bound to exactly one channel with {@link Upload}, and every channel must have
 * a {@link UploadFormatSpec} entry in {@link UploadFormatCatalog}. The endpoint
 * census gate fails when either side is missing, so a new upload endpoint with
 * a loose whitelist can never merge silently.
 */
public enum UploadChannel {
    /** Document chain upload (extraction sources). */
    DOC_CHAIN,
    /** Bulk case import (including the failed-row retry pass). */
    IMPORT_CASES,
    /** Bulk requirement-point import. */
    IMPORT_REQUIREMENTS,
    /** User roster import. */
    USER_IMPORT,
    /** Chat composer image attachment. */
    CHAT_IMAGE,
    /** Chat composer document attachment . */
    CHAT_DOC,
    /** Work-item comment image attachment. */
    COMMENT_ATTACHMENT,
    /** API contract import wizard. */
    SPEC_IMPORT,
    /** Mock stub payload wizard (browser-side reader, no server endpoint). */
    MOCK_STUB,
    /** Skill market pack import. */
    SKILL_MARKET,
    /** Tool market pack import. */
    TOOL_MARKET,
    /** Plugin descriptor registration. */
    PLUGIN_REGISTRY,
    /** App-auto install package upload. */
    APP_PACKAGE,
    /** Perf dataset csv upload. */
    PERF_DATASET
}
