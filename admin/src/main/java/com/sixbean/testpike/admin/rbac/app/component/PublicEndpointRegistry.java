package com.sixbean.testpike.admin.rbac.app.component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;


public enum PublicEndpointRegistry {

 
    AUTH_LOGIN("POST", "/api/v1/auth/login", "exchange local username/password for a JWT before login"),
 
    AUTH_SSO_AUTHORIZE_URL("GET", "/api/v1/auth/sso/authorize-url", "fetch the OAuth2 authorize redirect before login"),
 
    AUTH_SSO_LOGIN("POST", "/api/v1/auth/sso/login", "exchange the OAuth2 code for a session token before login"),
 
    AUTH_LOGOUT("POST", "/api/v1/auth/logout", "logout revocation of the caller's own session"),
 
    AUTH_REFRESH("POST", "/api/v1/auth/refresh", "silent renewal of the caller's own session"),
 
    USERS_ME_GET("GET", "/api/v1/users/me", "own profile (login only)"),
 
    USERS_ME_PUT("PUT", "/api/v1/users/me", "edit own profile (K5, affects the caller only)"),
 
    USERS_ME_PASSWORD("PUT", "/api/v1/users/me/password", "change own password (K5, affects the caller only)"),
 
    USERS_ME_PERMS("GET", "/api/v1/users/me/perms", "read own permission points (UI visibility data source)"),
 
    ME_PERMISSIONS("GET", "/api/v1/me/permissions", "read own K12 permission codes (UI button visibility data source)"),
 
    REPORTS_CALIBERS("GET", "/api/v1/reports/calibers", "caliber list, read-only (hover data source, no user data)"),
 
    STORAGE_FILES_GET("GET", "/storage/files/**", "signed presigned download (holder = bearer of the signed credential, HMAC three factorsverified in core)"),
 
    STORAGE_FILES_PUT("PUT", "/storage/files/**", "signed presigned direct upload (holder = bearer of the signed credential)"),
 
    CI_BADGE_SVG("GET", "/open/badge/{badgeToken}.svg", "CI status badge public read-only (T211, served by the api service; unauthenticated read + non-enumerable UUID token = V59 badge_token + 60s cache)"),
 /** Public dialog-snapshot share door ( P2: served by the api service at
 * /open/chat-share/{shareToken}; same posture as the badge entry — this registry
 * only feeds the contract-consistency gate, the api service has no Spring
 * Security so the face is naturally unauthenticated). Safety = the frozen copy
 * is masked at creation time, the token is a non-enumerable UUID (V332), expiry
 * self-destructs and the owner can revoke; read-only for link holders. */
    CHAT_SHARE_VIEW("GET", "/open/chat-share/{shareToken}", "dialog snapshot read-only share door (T438 P2, served by the api service; frozen copy readable without login, token = non-enumerable UUID, revoke/expiry takes effect immediately, no-store)"),
 
    FEISHU_CALLBACK("POST", "/open/feishu/callback", "Feishu interactive card button callback (T252, served by the api service; X-Lark signature verification + replay protection + idempotent fail-closed, public face = bearer of the signed credential)"),
 
    HELP_DOCS_LIST("GET", "/api/v1/help/docs", "chaptercatalogread-only (V12/T241, login only)"),
    HELP_DOCS_DETAIL("GET", "/api/v1/help/docs/{domainCode}", "domain chapter detail, read-only (V12/T241, domain code = alpha single-segment wildcard)"),

 
    CASES_LIST("GET", "/api/v1/cases", "case list (K6 project-member / H1 isolation gate)"),
    
    CASES_GET("GET", "/api/v1/cases/{id}", "case detail (K6 project-member / H1 isolation gate)"),
 
    CASES_REFERENCES("GET", "/api/v1/cases/{id}/references", "referenced-by-plans hint (K6 project-member gate)"),
    /** Pending flaky restore proposals : project-member
 * visibility enforced by ProjectAccessGuard in the controller, same posture
 * as the case list/detail pair; no functional permission point applies. */
    CASES_FLAKY_PROPOSALS("GET", "/api/v1/cases/flaky-proposals", "Flaky flaky re-probe pending-confirmation list (K6 project-member gate)"),
 
    CASES_CREATE("POST", "/api/v1/cases", "manual case creation (K6 member and non-development gate)"),
    
    CASES_UPDATE("PUT", "/api/v1/cases/{id}", "manual case edit (K6 member and non-development gate)"),
    
    CASES_DELETE("DELETE", "/api/v1/cases/{id}", "soft-delete case (K6 project lead / system-admin role gate)"),
 
    CASES_REVIEW("POST", "/api/v1/cases/{id}/review", "case review action (perm:review:case-review capability / project owner / assigned reviewer gate)"),
    
    CASES_BATCH_REVIEW("POST", "/api/v1/cases/batch-review", "batch review (perm:review:case-review capability / project owner / admin gate)"),
    
    CASES_REVIEW_LOCK_ACQUIRE("POST", "/api/v1/cases/{id}/review-lock", "acquire review lock (same eligibility as the review action)"),
    
    CASES_REVIEW_LOCK_HEARTBEAT("PUT", "/api/v1/cases/{id}/review-lock/heartbeat", "review-lock heartbeat (lock holder)"),
    
    CASES_REVIEW_LOCK_RELEASE("DELETE", "/api/v1/cases/{id}/review-lock", "release review lock (idempotent)"),
 
    CASES_ASSIGN("POST", "/api/v1/cases/{id}/assign", "single assign (perm:case:case-assign capability / project owner / admin gate)"),
    
    CASES_BATCH_ASSIGN("POST", "/api/v1/cases/batch-assign", "batch assign (perm:case:case-assign capability / project owner / admin gate)"),

    // Batch delete walks every ticked row through the same single-delete door, so
    // one row the caller cannot delete voids the whole batch before any write.
    CASES_BATCH_DELETE("POST", "/api/v1/cases/batch-delete", "batch soft delete (K6 case owner / project admin / system-admin gate, same as the single delete)"),
 
    CASES_SCRIPT_GET("GET", "/api/v1/cases/{id}/script", "script view (K6 project-member gate)"),
 
    CASES_FLOWCHART_GET("GET", "/api/v1/cases/{id}/flowchart", "flowchart view (K6 project-member gate)"),
 
    CASES_FLOWCHART_PREVIEW("POST", "/api/v1/cases/{id}/flowchart/preview", "flowchart draft preview (K6 project-member gate)"),
 
    CASES_RERUN_HINT("POST", "/api/v1/cases/{id}/rerun-hint", "rerun hint query (K6 member and non-development gate)"),
 
    PLANS_LIST("GET", "/api/v1/plans", "plan list (K6 project-member / H1 isolation gate)"),
    
    PLANS_CREATE("POST", "/api/v1/plans", "create plan (K6 project-member gate)"),
    
    PLANS_GET("GET", "/api/v1/plans/{id}", "plan detail (K6 project-member / H1 isolation gate)"),
    
    PLANS_CASES("GET", "/api/v1/plans/{id}/cases", "case rows inside the plan (K6 project-member gate)"),
    
    PLANS_UPDATE("PUT", "/api/v1/plans/{id}", "edit plan (K6 project lead role gate)"),
 
    PLANS_ASSIGN("POST", "/api/v1/plans/{id}/assign", "assign plan executor (perm:case:case-assign capability / project owner / admin gate)"),
    
    PLANS_PUBLISH("POST", "/api/v1/plans/{id}/publish", "publish plan (K6 project lead role gate)"),
    
    PLANS_GEN_BATCHES("POST", "/api/v1/plans/{id}/generate-batches", "generate batches (K6 project lead role gate)"),
    
    PLANS_COMPLETION_CHECK("GET", "/api/v1/plans/{id}/completion-check", "completion check (K6 project lead role gate)"),
    
    PLANS_CANCEL("POST", "/api/v1/plans/{id}/cancel", "cancel plan (K6 project lead role gate)"),
    
    PLANS_DELETE("DELETE", "/api/v1/plans/{id}", "delete plan (K6 project lead role gate)"),
    
    PLANS_DEVIATION_ADD("POST", "/api/v1/plans/{id}/deviations", "deviation record (K6 project-member gate)"),
    
    PLANS_DEVIATION_LIST("GET", "/api/v1/plans/{id}/deviations", "deviation list (K6 project-member gate)"),
    
    PLANS_CASE_ALLOWED("GET", "/api/v1/plans/{id}/case-allowed", "execution eligibility check (K6 project-member gate)"),
 
    BATCHES_DELETE_TEMPLATE("DELETE", "/api/v1/batches/templates/{templateId}",
            "delete batch template (K6 creator / project lead entity-level gate)"),
 
    BATCHES_TEMPLATE_SCHEDULE("PUT", "/api/v1/batches/templates/{templateId}/schedule",
            "template schedule-reuse config (K6 member + core creator/lead entity-level gate)"),
 /** Batch execution cursor window over the process-event ledger (R62 B-face
  *  tail door; read-only, ownership guarded in code from the batch row —
  *  same posture as EXPLORE_SESSION_PROCESS_EVENTS, no permission key). */
    BATCH_PROCESS_EVENTS("GET", "/api/v1/batches/{id}/process-events",
            "batch process-event cursor window (read-only, ownership guarded in code)"),
 /** R67 revisit door: per-run history rows of the batch tail, read-only,
  *  ownership guarded in code from the batch row — same posture as the
  *  cursor window above, no permission key. */
    BATCH_PROCESS_RUNS("GET", "/api/v1/batches/{id}/process-runs",
            "batch run history (read-only, ownership guarded in code)"),
 
    SCHEDULE_FIRES_LIST("GET", "/api/v1/schedule/fires", "scheduled fire trail list (K6 project-member / H1 isolation gate)"),
 /** Cron next-fire preview (B-8; pure read-only computation over the caller's
     *  own cron text — touches no project resource, so no H1 guard and no
     *  permission key apply; login-only, same member-level exemption family). */
    SCHEDULE_CRON_PREVIEW("GET", "/api/v1/schedule/cron-preview", "cron next-fire preview (login-only read-only pure computation, touches no project resource)"),
 
    REPORTS_EXPORT_TASKS("GET", "/api/v1/reports/export-tasks", "export task list (K6 project-member / H1 isolation gate)"),
    
    REPORTS_EXPORT_TASK_DOWNLOAD("GET", "/api/v1/reports/export-tasks/{id}/download",
            "export task download (K6 project member + H1 isolation gate)"),
 
    REPORTS_TEST_LIST("GET", "/api/v1/reports", "summary report list (K6 project-member / H1 isolation gate)"),
    
    REPORTS_TEST_GET("GET", "/api/v1/reports/{id}", "summary report detail (K6 project-member / H1 isolation gate)"),
    
    REPORTS_TEST_EXPORT("GET", "/api/v1/reports/{id}/export", "summary report export (K6 project-member / H1 isolation gate)"),
 
    REPORT_CENTER_LIST("GET", "/api/v1/report-center", "report center snapshot list (K6 member / ADMIN data-scope gate)"),
    
    REPORT_CENTER_GET("GET", "/api/v1/report-center/{id}", "report center snapshot detail (K6 member / ADMIN gate)"),
    
    REPORT_CENTER_EXPORT("GET", "/api/v1/report-center/{id}/export", "report center export (K6 member / ADMIN gate)"),
 // Program-lens dashboard feed: read-only bridge, the visible-project segment is decided
 // on core per the caller (same data-scope law as REPORT_CENTER_LIST above).
    REPORT_CENTER_PROGRAM_OVERVIEW("GET", "/api/v1/report-center/program-overview",
            "report center program overview (K6 member / ADMIN data-scope gate, project slice decided in core)"),
 
    TOOLS_LIST("GET", "/api/v1/tools", "tool list (K6 project-member / H1 isolation gate)"),
    
    TOOLS_GET("GET", "/api/v1/tools/{id}", "tool detail (K6 project-member / H1 isolation gate)"),
 
    TOOLS_DETAIL("GET", "/api/v1/tools/{id}/detail", "tool full detail (K6 project-member / H1 isolation gate)"),
 
    TOOLS_VERSIONS("GET", "/api/v1/tools/{id}/versions", "tool version history (K6 project-member / H1 isolation gate)"),
 
    TOOLS_VERSION_GET("GET", "/api/v1/tools/{id}/versions/{ver}", "tool single-version snapshot (K6 project-member / H1 isolation gate)"),
 
    TOOLS_DOWNLOAD("GET", "/api/v1/tools/{id}/download", "tool download (K6 project-member / H1 isolation gate, audited centrally in core)"),
 
    TOOLS_ROLLBACK("POST", "/api/v1/tools/{id}/rollback", "tool version rollback (K6 lead / ADMIN role gate)"),
    
    TOOLS_CREATE("POST", "/api/v1/tools", "create tool (K6 lead / ADMIN role gate)"),
    
    TOOLS_UPDATE("PUT", "/api/v1/tools/{id}", "edit tool (K6 lead / ADMIN role gate)"),
    
    TOOLS_DELETE("DELETE", "/api/v1/tools/{id}", "delete tool (K6 lead / ADMIN role gate)"),
 
    TOOLS_SUBMIT("POST", "/api/v1/tools/{id}/submit", "submit tool approval (K6 lead / ADMIN role gate)"),
    
    TOOLS_APPROVE("POST", "/api/v1/tools/{id}/approve", "tool approval approve (K6 lead / ADMIN role gate)"),
    
    TOOLS_REJECT("POST", "/api/v1/tools/{id}/reject", "tool approval reject (K6 lead / ADMIN role gate)"),
    
    TOOLS_RETIRE("POST", "/api/v1/tools/{id}/retire", "tool retire (K6 lead / ADMIN role gate)"),
    
    TOOL_MARKET_IMPORT("POST", "/api/v1/tool-market/import", "tool market import (K6 lead / ADMIN role gate)"),
    
    TOOL_MARKET_LIST("GET", "/api/v1/tool-market", "tool market list (login only, published read-only view)"),
    
    TOOL_MARKET_DOWNLOAD("GET", "/api/v1/tool-market/{id}/download", "tool market download (login only)"),
    
    PROJECT_TOOLS_GET("GET", "/api/v1/projects/{id}/tools", "read project tool enablement set (K6 lead role gate)"),
    
    PROJECT_TOOLS_PUT("PUT", "/api/v1/projects/{id}/tools", "save project tool enablement set (K6 lead role gate)"),
    
    SKILLS_CREATE("POST", "/api/v1/skills", "create SKILL (K6 lead / ADMIN role gate)"),
    
    SKILLS_UPDATE("PUT", "/api/v1/skills/{id}", "edit SKILL (K6 lead / ADMIN role gate)"),
    
    SKILLS_DELETE("DELETE", "/api/v1/skills/{id}", "delete SKILL (K6 lead / ADMIN role gate)"),
    
    SKILLS_SUBMIT("POST", "/api/v1/skills/{id}/submit", "submit SKILL approval (creator role gate)"),
    
    SKILLS_APPROVE("POST", "/api/v1/skills/{id}/approve", "SKILL approval approve (K6 lead / ADMIN role gate)"),
    
    SKILLS_REJECT("POST", "/api/v1/skills/{id}/reject", "SKILL approval reject (K6 lead / ADMIN role gate)"),
    
    SKILLS_RETIRE("POST", "/api/v1/skills/{id}/retire", "SKILL retire (K6 lead / ADMIN role gate)"),
    
    SKILL_MARKET_IMPORT("POST", "/api/v1/skill-market/import", "SKILL market import (K6 lead / ADMIN role gate)"),
    
    PROJECT_SKILLS_GET("GET", "/api/v1/projects/{id}/skills", "project SKILL binding set read (K6 lead role gate)"),
    
    PROJECT_SKILLS_PUT("PUT", "/api/v1/projects/{id}/skills", "project SKILL binding set save (K6 lead role gate)"),
 // ==== project-memory ledger write-door exemptions current
 // face = ADMIN ∪ project lead; any non-VIEW key hit-set would shrink or widen
 // that population = drift, mount forbidden — skills-domain write-path precedent.
 // Read doors mount perm:aichat:project-memory instead, not in this face) ====
    /** Manual ledger entry creation (K6 lead/ADMIN role gate). */
    PROJECT_MEMORY_CREATE("POST", "/api/v1/project-memory", "manual project memory entry (K6 lead / ADMIN role gate)"),
    /** Enable/disable injection state (same gate). */
    PROJECT_MEMORY_STATUS("PUT", "/api/v1/project-memory/{id}/status", "project memory enable/disable (K6 lead / ADMIN role gate)"),
    /** Soft-delete into recycle bin (same gate). */
    PROJECT_MEMORY_DELETE("DELETE", "/api/v1/project-memory/{id}", "move project memory to recycle bin (K6 lead / ADMIN role gate)"),
    /** Restore from recycle bin (same gate). */
    PROJECT_MEMORY_RESTORE("POST", "/api/v1/project-memory/{id}/restore", "restore project memory from recycle bin (K6 lead / ADMIN role gate)"),
    // confirmation-door reject rides the same K6 write door as its siblings.
    PROJECT_MEMORY_REJECT("POST", "/api/v1/project-memory/{id}/reject", "reject pending-confirmation memory entry (K6 lead / ADMIN role gate)"),
 
    AI_GENERATE("POST", "/api/v1/ai/generate", "AI single generation (K6 member and non-development gate)"),

    AI_GENERATE_ADAPTIVE_ROUND("POST", "/api/v1/ai/generate/adaptive-round",
            "AI adaptive multi-round generation: one call runs the whole supervisor loop and returns its terminal shape (K6 member and non-development gate, same law as the single generation entry)"),

    AI_GENERATE_ADAPTIVE_ROUND_ANCHOR("POST", "/api/v1/ai/generate/adaptive-round/anchor",
            "AI adaptive multi-round anchor row: books the task row the shared tail drawer follows before the loop starts (K6 member and non-development gate, same law as the round entry)"),
    
    AI_TASK_GET("GET", "/api/v1/ai/tasks/{id}", "AI task query (K6 project-member / H1 isolation gate)"),
    
    AI_TASK_RETRY("POST", "/api/v1/ai/tasks/{id}/retry", "AI task retry (K6 member and non-development gate)"),
    /** Task stop door (same write law as retry; the stop semantic lives single-source in core). */
    AI_TASK_CANCEL("POST", "/api/v1/ai/tasks/{id}/cancel", "AI task stop (K6 member and non-development gate)"),
    /** Question-card answer door (same write law as retry/stop; the answer semantic lives single-source in core). */
    AI_TASK_ANSWER("POST", "/api/v1/ai/tasks/{id}/answer", "AI task parked-run answer (K6 member and non-development gate)"),
    /** Script repair clarify doors (same write law as the AI task retry/stop pair: project member of
     * the case's own project and not the read-only developer; no permission key, guarded in code). */
    SCRIPT_REPAIR_ANSWER("POST", "/api/v1/script-repairs/answer", "script repair parked-run answer (K6 member and non-development gate)"),
    SCRIPT_REPAIR_PROCESS_EVENTS("GET", "/api/v1/script-repairs/cases/{caseId}/process-events",
            "script repair process detail cursor window (read-only, ownership guarded in code)"),
    /** Generation process-event doors (02 ): read-only tail window + SSE stream;
 * no permission key — the ownership gate (project member of the task's own project)
 * runs in-code, same posture as the extraction tail doors. */
    AI_TASK_PROCESS_EVENTS("GET", "/api/v1/ai/tasks/{id}/process-events", "generateprocess detail cursor window (read-only, ownership guarded in code)"),
    
    WEB_ELEMENT_SURVEY_PROCESS_EVENTS("GET", "/api/v1/web-elements/survey/{sessionId}/process-events", "page survey process detail cursor window (read-only, ownership guarded in code)"),
    WEB_ELEMENT_LOCATE_PROCESS_EVENTS("GET", "/api/v1/web-elements/{id}/locate-process-events", "locate test per-anchor process window (read-only, ownership guarded in code)"),
    AI_TASK_PROCESS_EVENTS_STREAM("GET", "/api/v1/ai/tasks/{id}/process-events/stream", "generateprocess detail SSE stream (read-only channel, ownership guarded in code)"),
 
    AI_BATCH_ESTIMATE("POST", "/api/v1/ai/batch/estimate", "batch cost estimate (K6 member and non-development gate)"),
 
    AI_BATCH_LIMIT("GET", "/api/v1/ai/batch/limit", "batch limit read (K6 login gate; K8 dynamic-value display chain)"),
    
    AI_BATCH_GENERATE("POST", "/api/v1/ai/batch-generate", "AI batch generation (K6 member and non-development gate)"),
    
    AI_BATCH_GET("GET", "/api/v1/ai/batches/{id}", "batch progress query (K6 project-member / H1 isolation gate)"),
 // Stage-0 scenario preview pair (generation-chain pre-selection draft enumeration,
 // nothing persisted as cases): run leg guarded by assertCanWriteCase (same law as
 // AI_BATCH_ESTIMATE), list leg re-reads rows first then checks row ownership with
 // assertCanView — an empty list carries no cross-project surface.
    AI_BATCH_SCENARIO_PREVIEW_RUN("POST", "/api/v1/ai/batch/scenario-preview",
            "stage-0 scenario preview single-row run (K6 member and non-development gate, same law as the batch estimate; persists no cases)"),
    AI_BATCH_SCENARIO_PREVIEWS_LIST("GET", "/api/v1/ai/batch/scenario-previews",
            "stage-0 scenario preview batch read-back (read rows first then member gate on row ownership; an empty list carries no cross-project surface)"),
 
    AI_DOCUMENTS_LIST("GET", "/api/v1/ai/documents", "document list (K6 project-member / H1 isolation gate)"),
    
    AI_DOCUMENTS_UPLOAD("POST", "/api/v1/ai/documents", "document upload (K6 lead / ADMIN and non-development gate)"),

    AI_DOCUMENTS_UPLOAD_BATCH("POST", "/api/v1/ai/documents/batch",
            "batch document upload, one write check for the whole batch then the single-file pipeline per file (K6 lead / ADMIN and non-development gate)"),
    
    AI_DOCUMENTS_GET("GET", "/api/v1/ai/documents/{id}", "document detail (K6 project-member / H1 isolation gate)"),
    
    AI_DOCUMENTS_DELETE("DELETE", "/api/v1/ai/documents/{id}", "document delete (K6 lead / ADMIN and non-development gate)"),
    
    AI_DOCUMENTS_EXTRACT("POST", "/api/v1/ai/documents/{id}/extract", "requirement extraction submit (K6 lead / ADMIN and non-development gate)"),
    
    AI_DOCUMENTS_EXTRACTION("GET", "/api/v1/ai/documents/{id}/extraction", "extraction preview (K6 project-member / H1 isolation gate)"),
    
    AI_DOCUMENTS_CHUNK("GET", "/api/v1/ai/documents/{id}/chunks/{chunkId}",
            "raw chunk read-back (K6 project-member / H1 isolation gate)"),
    /** tail-f observation pair: the cursor window and the live SSE stream
 * of one extraction's process events. Both legs are read-only and run
 * assertCanView after fetching the row (same surface as the preview
 * read), so they join the ai-domain member-level exemption block. */
    AI_DOCUMENTS_EXTRACTION_EVENTS("GET", "/api/v1/ai/documents/{id}/extraction-events",
            "extractionprocess-event cursor window (K6 project-member / H1 isolation gate)"),
    AI_DOCUMENTS_EXTRACTION_EVENTS_STREAM("GET", "/api/v1/ai/documents/{id}/extraction-events/stream",
            "extractionprocess-event live stream (K6 project-member / H1 isolation gate)"),
    /** segment C1: channel-B spec-extraction tail window (read-only,
 * assertCanView after fetching the row — same member-level face as
 * the preview read, so it joins the same exemption block). */
    AI_DOCUMENTS_SPEC_EXTRACTION_EVENTS("GET", "/api/v1/ai/documents/{id}/spec-extraction-events",
            "spec extraction process-event cursor window (K6 project-member / H1 isolation gate)"),
    /** R67 revisit door: per-run history rows of the spec extraction tail. */
    AI_DOCUMENTS_SPEC_EXTRACTION_RUNS("GET", "/api/v1/ai/documents/{id}/spec-extraction-runs",
            "spec extraction run history (K6 project-member / H1 isolation gate)"),
    /** R67 revisit door: per-run history rows of the document extraction tail. */
    AI_DOCUMENTS_EXTRACTION_RUNS("GET", "/api/v1/ai/documents/{id}/extraction-runs",
            "extractionrun history (K6 project-member / H1 isolation gate)"),
    /** Image transcription tail window (read-only, assertCanView after
 * fetching the row — same member-level face as the spec tail doors). */
    AI_DOCUMENTS_IMAGE_PARSE_EVENTS("GET", "/api/v1/ai/documents/{id}/image-parse-events",
            "image transcription process-event cursor window (K6 project-member / H1 isolation gate)"),
    /** R67 revisit door: per-run history rows of the image transcription tail. */
    AI_DOCUMENTS_IMAGE_PARSE_RUNS("GET", "/api/v1/ai/documents/{id}/image-parse-runs",
            "image transcription run history (K6 project-member / H1 isolation gate)"),
    
    AI_DOCUMENTS_CONFIRM("POST", "/api/v1/ai/documents/{id}/confirm-extraction",
            "extraction checked items store (K6 lead / ADMIN and non-development gate)"),
    /** Full-store confirm : same write surface as the checkbox door. */
    AI_DOCUMENTS_CONFIRM_ALL("POST", "/api/v1/ai/documents/{id}/confirm-all-extraction",
            "extraction full store (K6 lead / ADMIN and non-development gate)"),
    /** Adoption of one booked conflict card: the write door is the very same
     * runtime guard surface as the confirm doors (assertCanWriteRequirement),
     * so this face joins the allowlist with identical semantics. */
    AI_DOCUMENTS_RESOLVE_CONFLICT("POST", "/api/v1/ai/documents/{id}/extraction/resolve-conflict",
            "adopt one conflict entry (K6 lead / ADMIN and non-development gate)"),
    /** Explicit cancel of a running extraction (write door = same surface as upload/extract). */
    AI_DOCUMENTS_EXTRACTION_CANCEL("POST", "/api/v1/ai/documents/{id}/extraction-cancel",
            "cancel extraction (K6 lead / ADMIN and non-development gate)"),
    /** Impact preview of a document delete: derived requirement points, linked cases, knowledge copies (read door = assertCanView). */
    AI_DOCUMENTS_DELETION_IMPACT("GET", "/api/v1/ai/documents/{id}/deletion-impact",
            "document delete impact preview (K6 project-member / H1 isolation gate)"),
    /** In-place category edit (write door = same surface as upload; lock 40901 is decided by core alone). */
    AI_DOCUMENTS_UPDATE_CATEGORY("PATCH", "/api/v1/ai/documents/{id}/category",
            "document category inline edit (K6 lead / ADMIN and non-development gate)"),
    /** In-place usage-switch group edit (write door = same surface as upload; scope = one row). */
    AI_DOCUMENTS_UPDATE_USAGE_SWITCHES("PATCH", "/api/v1/ai/documents/{id}/usage-switches",
            "document usage-switch inline edit (K6 lead / ADMIN and non-development gate)"),
    /** Failed-image re-dispatch door: core rotates the generation token (write door = same surface as upload/extract). */
    AI_DOCUMENTS_REPARSE("POST", "/api/v1/ai/documents/{id}/reparse",
            "image re-parse dispatch (K6 owner/ADMIN, non-dev write gate)"),
    /** Picture-text confirmation queue read (same view door as the document detail). */
    AI_DOCUMENTS_IMAGE_LINKS_QUEUE("GET", "/api/v1/ai/documents/{id}/image-links/queue",
            "picture-text pending queue read (K6 project member, H1 isolation gate)"),
    /** One-click confirm of a pending picture-text pair (write door = same surface as upload). */
    AI_DOCUMENTS_IMAGE_LINKS_CONFIRM("POST", "/api/v1/ai/documents/{id}/image-links/{linkId}/confirm",
            "picture-text link confirm (K6 owner/ADMIN, non-dev write gate)"),
    /** One-click refuse of a pending picture-text pair (write door = same surface as upload). */
    AI_DOCUMENTS_IMAGE_LINKS_REJECT("POST", "/api/v1/ai/documents/{id}/image-links/{linkId}/reject",
            "picture-text link reject (K6 owner/ADMIN, non-dev write gate)"),
    /** Original-picture url of one queue row (same view door as the queue read). */
    AI_DOCUMENTS_IMAGE_LINKS_VIEW_URL("GET", "/api/v1/ai/documents/{id}/image-links/{linkId}/view-url",
            "picture-text row original-picture url (K6 project member, H1 isolation gate)"),
    /** Reviewer supplement of one queue row's picture (write door = same surface as the verdict). */
    AI_DOCUMENTS_IMAGE_LINKS_SUPPLEMENT("PUT", "/api/v1/ai/documents/{id}/image-links/{linkId}/supplement",
            "picture-text row reviewer supplement (K6 owner/ADMIN, non-dev write gate)"),
    /** Archived OCR text of one queue row's picture (same view door as the queue read). */
    AI_DOCUMENTS_IMAGE_LINKS_OCR_TEXT("GET", "/api/v1/ai/documents/{id}/image-links/{linkId}/ocr-text",
            "picture-text row archived OCR text (K6 project member, H1 isolation gate)"),
    /** Single-picture rerun of one queue row (write door = same surface as upload/parse). */
    AI_DOCUMENTS_IMAGE_LINKS_RETRANSCRIBE("POST",
            "/api/v1/ai/documents/{id}/image-links/{linkId}/retranscribe",
            "picture-text row single-picture rerun (K6 owner/ADMIN, non-dev write gate)"),
    /** Document-set grouping doors: reads pass the member view gate, writes
     *  pass the requirement-input write gate; id-addressed mutations authorise
     *  against the project the row reports (get-first), same posture as the
     *  document detail/delete pair. */
    AI_DOC_SETS_LIST("GET", "/api/v1/ai/doc-sets", "doc set list (K6 project-member / H1 isolation gate)"),
    AI_DOC_SETS_CREATE("POST", "/api/v1/ai/doc-sets", "create doc set (K6 lead / ADMIN and non-development gate)"),
    AI_DOC_SETS_GET("GET", "/api/v1/ai/doc-sets/{id}", "doc set detail (K6 project-member / H1 isolation gate)"),
    AI_DOC_SETS_RENAME("PATCH", "/api/v1/ai/doc-sets/{id}", "rename doc set (K6 lead / ADMIN and non-development gate)"),
    AI_DOC_SETS_DELETE("DELETE", "/api/v1/ai/doc-sets/{id}", "delete doc set (K6 lead / ADMIN and non-development gate)"),
    AI_DOC_SETS_ASSIGN("POST", "/api/v1/ai/doc-sets/{id}/assign", "add document to doc set (K6 lead / ADMIN and non-development gate)"),
    AI_DOC_SETS_UNASSIGN("POST", "/api/v1/ai/doc-sets/unassign", "remove document from doc set (K6 lead / ADMIN and non-development gate)"),
    AI_DOC_SETS_EXTRACT("POST", "/api/v1/ai/doc-sets/{id}/extract", "start joint doc-set extraction (K6 lead / ADMIN and non-development gate)"),
 
    DOC_CHANGE_ANALYSES_LIST("GET", "/api/v1/doc-change-analyses",
            "change analysis review queue (K6 project-member / H1 isolation gate)"),
    
    DOC_CHANGE_ANALYSES_REANALYZE("POST", "/api/v1/doc-change-analyses/reanalyze",
            "re-upload change analysis trigger (K6 lead / ADMIN and non-development gate)"),
    
    DOC_CHANGE_ANALYSES_HANDLE("POST", "/api/v1/doc-change-analyses/{id}/handle",
            "change analysis disposition trail (write gate via row-ownership reverse lookup)"),
    /** Pre-generate anchored revision-draft cards when the disposition view
     *  opens (write gate = the row's owning project, same shape as handle). */
    DOC_CHANGE_ANALYSES_PREGEN_DRAFTS("POST", "/api/v1/doc-change-analyses/{id}/pregen-drafts",
            "Requirement revision-draft pre-generation (row-ownership write gate)"),
 
    API_SPECS_LIST("GET", "/api/v1/api-specs", "contract list (K6 project-member / H1 isolation gate)"),
    
    API_SPECS_UPLOAD("POST", "/api/v1/api-specs", "contract upload (K6 lead / ADMIN and non-development gate)"),

    API_SPECS_IMPORT_MATERIAL("POST", "/api/v1/api-specs/import-material",
            "Contract capture-material import (same K6 owner/ADMIN non-dev write gate as upload)"),
 
    API_SPECS_FETCH_URL("POST", "/api/v1/api-specs/fetch-url",
            "contract URL fetch (K6 lead / ADMIN and non-development gate)"),
    
    API_SPECS_HISTORY("GET", "/api/v1/api-specs/history", "contract version chain (K6 project-member / H1 isolation gate)"),
    
    API_SPECS_GET("GET", "/api/v1/api-specs/{id}", "contract version detail (member gate via row-ownership reverse lookup)"),
 
    API_SPEC_SUBS_CREATE("POST", "/api/v1/api-specs/subscriptions",
            "contract subscription create (K6 lead / ADMIN and non-development gate)"),
    
    API_SPEC_SUBS_LIST("GET", "/api/v1/api-specs/subscriptions",
            "contract subscription list (K6 project-member / H1 isolation gate)"),
    
    API_SPEC_SUBS_UPDATE("PUT", "/api/v1/api-specs/subscriptions/{id}",
            "contract subscription edit (K6 lead / ADMIN and non-development gate / row-ownership reverse lookup)"),
    
    API_SPEC_SUBS_DELETE("DELETE", "/api/v1/api-specs/subscriptions/{id}",
            "contract subscription delete (K6 lead / ADMIN and non-development gate / row-ownership reverse lookup)"),
 
    API_SPEC_PREVIEWS_GENERATE("POST", "/api/v1/api-spec-previews/generate/{specId}",
            "import preview generation (K6 lead / ADMIN and non-development gate / row-ownership reverse lookup)"),
    
    API_SPEC_PREVIEWS_GET("GET", "/api/v1/api-spec-previews/{id}",
            "import preview detail (K6 project-member / H1 isolation gate / row-ownership reverse lookup)"),
    
    API_SPEC_PREVIEWS_APPLY("POST", "/api/v1/api-spec-previews/{id}/apply",
            "import checked rows write (K6 lead / ADMIN and non-development gate / row-ownership reverse lookup)"),
    
    API_SPEC_PREVIEWS_EXTRACT("POST", "/api/v1/api-spec-previews/extract-from-document",
            "spec document extraction trigger (K6 lead / ADMIN and non-development gate / document-ownership reverse lookup)"),
    
    API_SPEC_PREVIEWS_BY_DOC("GET", "/api/v1/api-spec-previews/by-document/{documentId}",
            "extraction result page by document (K6 project-member / H1 isolation gate / document-ownership reverse lookup)"),
    // Change-review queue endpoints: the authoritative checks stay in the
    // ProjectAccessGuard (read paths = assertCanView members/H1, write paths =
    // assertCanWriteRequirement with row-ownership reverse lookup), same shape
    // as the F3 doc-change-analyses precedent — no catalog key overlaps both
    // guard sides, so these register as member-level exemptions.
    /** Pending-disposition queue page (project members, H1). */
    API_SPEC_CHANGE_ANALYSES_LIST("GET", "/api/v1/api-spec-change-analyses",
            "contract change analysis queue page (K6 project-member / H1 isolation gate)"),
    /** Queue row detail (member read after the row's project is resolved). */
    API_SPEC_CHANGE_ANALYSES_GET("GET", "/api/v1/api-spec-change-analyses/{id}",
            "queue row detail (member gate via row-ownership reverse lookup)"),
    /** Analysis row by new spec id (read-side twin of the single trigger door). */
    API_SPEC_CHANGE_ANALYSES_BY_SPEC("GET", "/api/v1/api-spec-change-analyses/by-spec/{newSpecId}",
            "fetch analysis rows by new contract version (member gate via row-ownership reverse lookup)"),
    /** Trigger re-analysis (requirement-write gate of the owning project). */
    API_SPEC_CHANGE_ANALYSES_REANALYZE("POST", "/api/v1/api-spec-change-analyses/reanalyze",
            "contract change analysis trigger (K6 lead / ADMIN and non-development gate)"),
    /** Disposition trace on one row (write gate after row-ownership lookup). */
    API_SPEC_CHANGE_ANALYSES_HANDLE("POST", "/api/v1/api-spec-change-analyses/{id}/handle",
            "change analysis disposition trail (write gate via row-ownership reverse lookup)"),
    /** All-or-nothing batch disposition (same write gate per row). */
    API_SPEC_CHANGE_ANALYSES_HANDLE_BATCH("POST", "/api/v1/api-spec-change-analyses/handle-batch",
            "change analysis batch disposition (K6 lead / ADMIN and non-development gate, per-row ownership reverse lookup)"),
 
    DATA_FACTORIES_LIST("GET", "/api/v1/data-factories", "data-factory script list (K6 project-member / H1 isolation gate)"),
    
    DATA_FACTORIES_CREATE("POST", "/api/v1/data-factories", "create data-factory script (K6 lead / ADMIN role gate)"),
    
    DATA_FACTORIES_GET("GET", "/api/v1/data-factories/{id}", "data-factory script detail (K6 project-member / H1 isolation gate)"),
    
    DATA_FACTORIES_UPDATE("PUT", "/api/v1/data-factories/{id}", "edit data-factory script (K6 lead / ADMIN role gate)"),
    
    DATA_FACTORIES_DELETE("DELETE", "/api/v1/data-factories/{id}", "delete data-factory script (K6 lead / ADMIN role gate)"),
 
    DATA_FACTORIES_RUN("POST", "/api/v1/data-factories/{id}/run", "data-factory one-click run (K6 project-member gate)"),
    
    DATA_FACTORIES_RUNS("GET", "/api/v1/data-factories/{id}/runs", "data-factory run history (K6 project-member / H1 isolation gate)"),
    
    DATA_FACTORIES_RECENT_RUNS("GET", "/api/v1/data-factories/{id}/recent-runs",
            "data-factory latest run (K6 project-member / H1 isolation gate)"),
 
    DATA_POOL_ITEMS_LIST("GET", "/api/v1/data-factories/pool-items", "data pool list (K6 project-member / H1 isolation gate)"),
    
    DATA_POOL_ITEMS_STATUS("PUT", "/api/v1/data-factories/pool-items/{id}/status",
            "data pool status update (K6 lead / ADMIN role gate)"),
    
    DATA_POOL_ITEMS_DELETE("DELETE", "/api/v1/data-factories/pool-items/{id}",
            "data pool row delete (K6 lead / ADMIN role gate)"),
 
    DATA_FACTORIES_GENKIT_CATALOG("GET", "/api/v1/data-factories/genkit-catalog",
            "genkit function read-only catalog (global static projection, no project dimension)"),
 
    REQUIREMENTS_PROJECT_LIST("GET", "/api/v1/projects/{id}/requirements",
            "requirement list (K6 project-member / H1 isolation gate)"),
    
    REQUIREMENTS_PROJECT_CREATE("POST", "/api/v1/projects/{id}/requirements",
            "createrequirement (K6 lead / ADMIN and non-development gate)"),
    
    REQUIREMENTS_PROJECT_UPDATE("PUT", "/api/v1/projects/{id}/requirements/{id}",
            "editrequirement (K6 lead / ADMIN and non-development gate)"),
    
    REQUIREMENTS_PROJECT_DELETE("DELETE", "/api/v1/projects/{id}/requirements/{id}",
            "deleterequirement (K6 lead / ADMIN and non-development gate)"),
 
    REQUIREMENTS_LINK_CASES("POST", "/api/v1/requirements/{id}/cases",
            "link requirement to case (K6 member and non-development gate)"),
    
    REQUIREMENTS_UNLINK_CASE("DELETE", "/api/v1/requirements/{id}/cases/{id}",
            "requirement unlink (K6 member and non-development gate)"),
 
    CASES_UNLINK_REQUIREMENT("DELETE", "/api/v1/cases/{id}/requirements/{id}",
            "unlink from the case side (K6 member and non-development gate)"),
    
    CASES_REQUIREMENTS_LIST("GET", "/api/v1/cases/{id}/requirements",
            "requirements linked to the case (K6 project-member / H1 isolation gate)"),
    
    REQUIREMENTS_LINKED_CASES("GET", "/api/v1/requirements/{id}/cases",
            "cases linked to the requirement (K6 project-member / H1 isolation gate)"),
 // Case-gap page behind the generation-entry chip: project-scoped read-only list of
 // requirements without an active case link (guard.assertCanView, same law as
 // REQUIREMENTS_PROJECT_LIST); switch-off refusal passes through from core.
    REQUIREMENTS_PROJECT_UNCOVERED("GET", "/api/v1/projects/{id}/requirements/uncovered",
            "requirement page without cases (K6 project-member / H1 isolation gate; generation entry chips data source)"),

    // Source-anchor reattachment: repairs a requirement whose original chunk row
    // went away with a document deletion or re-parse. Same law as the other
    // requirement write paths (K6 project lead / ADMIN and non-development gate).
    REQUIREMENTS_REANCHOR("POST", "/api/v1/requirements/{id}/reanchor",
            "relink one requirement to the chunk that now holds its text (K6 member and non-development gate)"),

    REQUIREMENTS_PROJECT_REANCHOR("POST", "/api/v1/projects/{id}/requirements/reanchor",
            "relink every open anchor loss of one project in one pass (K6 lead / ADMIN and non-development gate)"),

    // Same write law as the synchronous project reanchor, only launched as a
    // background run so the page polls a cursor instead of waiting on the sweep.
    REQUIREMENTS_PROJECT_REANCHOR_RUN("POST", "/api/v1/projects/{id}/requirements/reanchor-runs",
            "launch the project reanchor as a background run (K6 lead / ADMIN and non-development gate)"),

    // Batch delete of requirement points: rows commit on their own, per-item
    // refusals come back in the answer. Same write law as edit/delete.
    REQUIREMENTS_BATCH_DELETE("POST", "/api/v1/requirements/batch-delete",
            "move selected requirement points to the recycle bin (K6 member and non-development gate)"),
 
    COST_OVERVIEW("GET", "/api/v1/cost/overview", "cost aggregation overview (ADMIN global / K6 project lead chain)"),
    
    COST_BUDGET_GET("GET", "/api/v1/cost/budget/{id}", "read project budget (K6 lead / ADMIN role gate)"),
    
    COST_BUDGET_PUT("PUT", "/api/v1/cost/budget/{id}", "override project budget (K6 lead / ADMIN role gate)"),
 
    PROJECT_LLM_CONFIG_GET("GET", "/api/v1/projects/{id}/llm-config", "read project model config (K6 project-member gate)"),
    
    PROJECT_LLM_CONFIG_PUT("PUT", "/api/v1/projects/{id}/llm-config", "project model selection (K6 lead / ADMIN role gate)"),
 
    NOTIFICATIONS_MARK_READ("PUT", "/api/v1/notifications/{id}/read", "mark read (owner check in the service layer)"),
 
    NOTIFICATIONS_MARK_ALL_READ("PUT", "/api/v1/notifications/read-all", "mark all read (owner check in the service layer)"),
 
    API_TOKENS_LIST("GET", "/api/v1/api-tokens", "own Token list (owner self-service, decided in core)"),
    
    API_TOKENS_CREATE("POST", "/api/v1/api-tokens", "create own Token (owner self-service)"),

    /** Token detail read (owner ∪ ADMIN decided once in core; plaintext never leaves). */
    API_TOKENS_DETAIL("GET", "/api/v1/api-tokens/{id}", "single Token detail face (owner or ADMIN, decided in core)"),

    /** Second edit of the token face (name/scopes/pin/expiry; audited in core, secret untouched). */
    API_TOKENS_UPDATE("PUT", "/api/v1/api-tokens/{id}", "edit Token face (owner or ADMIN, decided in core)"),

    /** Rotate mints a fresh one-time plaintext for the same token identity. */
    API_TOKENS_ROTATE("POST", "/api/v1/api-tokens/{id}/rotate", "rotate Token secret (owner or ADMIN, decided in core)"),
    
    API_TOKENS_REVOKE("DELETE", "/api/v1/api-tokens/{id}/revoke", "revoke Token (own+ADMIN decided in core)"),
    /** GA3 per-token usage read (owner ∪ admin read-through decided once in core; binding a MANAGE key would shrink the self-service surface, so it stays exempt). */
    API_TOKENS_USAGE("GET", "/api/v1/api-tokens/{id}/usage", "token call statistics (owner or delegate viewer, decided in core)"),
    /** Catalog options for the token form allowlist picker; registry content is caller-independent and the core side answers with the visible set for the caller, so the bridge stays a pure pass-through exempt face. */
    API_TOKENS_MCP_TOOL_CATALOG("GET", "/api/v1/api-tokens/mcp-tool-catalog", "MCP tool catalog options (self-service read, decided in core)"),
 
    IMPORT_CASES("POST", "/api/v1/import/cases", "batch case import (K6 member and non-development gate)"),
    
    IMPORT_CASES_RETRY("POST", "/api/v1/import/cases/retry", "case import failure retry (K6 member and non-development gate)"),
    
    IMPORT_REQUIREMENTS("POST", "/api/v1/import/requirements", "batch requirement import (K6 lead / ADMIN and non-development gate)"),
 
    DELETE_REQUESTS_LIST("GET", "/api/v1/delete-requests", "delete request list (K6 project-member / H1 isolation gate)"),
    
    DELETE_REQUESTS_CREATE("POST", "/api/v1/delete-requests", "submit delete request (K6 lead / ADMIN and non-development gate)"),
    
    DELETE_REQUESTS_APPROVE("POST", "/api/v1/delete-requests/{id}/approve", "delete request approve (K6 lead / ADMIN gate)"),
    
    DELETE_REQUESTS_REJECT("POST", "/api/v1/delete-requests/{id}/reject", "delete request reject (K6 lead / ADMIN gate)"),
 
    SUITES_LIST("GET", "/api/v1/suites", "regression suite list (K6 project-member / H1 isolation gate)"),
    
    SUITES_CREATE("POST", "/api/v1/suites", "create regression suite (K6 lead / ADMIN role gate)"),
    
    SUITES_GET("GET", "/api/v1/suites/{id}", "regression suite detail (K6 project-member / H1 isolation gate)"),
    
    SUITES_UPDATE("PUT", "/api/v1/suites/{id}", "edit regression suite (K6 lead / ADMIN role gate)"),
    
    SUITES_DELETE("DELETE", "/api/v1/suites/{id}", "delete regression suite (K6 lead / ADMIN role gate)"),
 
    SUITES_RUN("POST", "/api/v1/suites/{id}/run", "one-click plan from regression suite (K6 lead / ADMIN role gate)"),
 
    EXECUTORS_TASKS_LIST("GET", "/api/v1/executors/tasks", "trial-run task list (K6 project-member / H1 isolation gate)"),
    
    EXECUTORS_TASK_GET("GET", "/api/v1/executors/tasks/{id}", "trial-run task detail (K6 project-member / H1 isolation gate)"),
    
    EXECUTORS_TASK_SCREENSHOTS("GET", "/api/v1/executors/tasks/{id}/screenshots",
            "screenshot preview (K6 project-member / H1 isolation gate)"),
 
    EXECUTORS_TASK_STEP_SNAPSHOTS("GET", "/api/v1/executors/tasks/{id}/step-snapshots",
            "step protocol snapshot (K6 project-member / H1 isolation gate)"),
 
    EXECUTORS_TASK_STEP_EVIDENCE("GET", "/api/v1/executors/tasks/{id}/step-evidence",
            "step evidence (K6 project-member / H1 isolation gate)"),
 
    EXECUTORS_TASK_MONITOR_FRAMES("GET", "/api/v1/executors/tasks/{id}/monitor-frames",
            "watch frame polling (K6 project-member / H1 isolation gate)"),
 
    EXPLORE_SESSIONS_LIST("GET", "/api/v1/explore/sessions", "exploration session list (K6 project-member / H1 isolation gate)"),
    
    EXPLORE_SESSION_GET("GET", "/api/v1/explore/sessions/{id}", "exploration session detail (K6 project-member / H1 isolation gate)"),
    EXPLORE_SESSION_PROCESS_EVENTS("GET", "/api/v1/explore/sessions/{id}/process-events",
            "exploration session process-event cursor window (read-only, ownership guarded in code)"),
 /** R67 revisit door: per-run history rows of the explore session tail,
  *  read-only, ownership guarded in code from the session row. */
    EXPLORE_SESSION_PROCESS_RUNS("GET", "/api/v1/explore/sessions/{id}/process-runs",
            "explorationsessionrun history (read-only, ownership guarded in code)"),
 /** Roam close panel: read-only anomaly rollup of one survey run,
  *  ownership guarded in code from the session row (same face as the
  *  sibling explore reads, none of which carry a perm key). */
    EXPLORE_SESSION_ROAM("GET", "/api/v1/explore/sessions/{id}/roam",
            "exploration roam panel (read-only, ownership guarded in code)"),
    
    EXPLORE_STEP_SCREENSHOT("GET", "/api/v1/explore/sessions/{id}/steps/{seq}/screenshot",
            "exploration step evidence presign (K6 project-member / H1 isolation gate)"),
 
    EXPLORE_SESSION_DELETE("DELETE", "/api/v1/explore/sessions/{id}",
            "exploration session cancel/cleanup (creator / ADMIN role gate)"),
    
    PROJECT_PLUGIN_APPLY("POST", "/api/v1/projects/{id}/plugins/{id}/apply",
            "install project plugin (K6 lead / ADMIN role gate)"),
 
    PROJECT_PLUGIN_UNINSTALL("DELETE", "/api/v1/projects/{id}/plugins/{id}",
            "uninstall project plugin (K6 lead / ADMIN role gate)"),
    
    PROJECT_PLUGIN_LIST("GET", "/api/v1/projects/{id}/plugins",
            "installed project plugin list (K6 member read)");

    private final String method;
    private final String pathPattern;
    private final String reason;
    
    private final Pattern compiled;

    PublicEndpointRegistry(String method, String pathPattern, String reason) {
        this.method = method;
        this.pathPattern = pathPattern;
        this.reason = reason;
        this.compiled = pathPattern.endsWith("/**") ? null : compilePath(pathPattern);
    }

    private static Pattern compilePath(String pattern) {
        Matcher seg = Pattern.compile("\\{[^/}]+}").matcher(pattern);
        StringBuilder regex = new StringBuilder();
        int last = 0;
        while (seg.find()) {
            regex.append(Pattern.quote(pattern.substring(last, seg.start())));
            regex.append("id".equals(seg.group().substring(1, seg.group().length() - 1))
                    ? "\\d+" : "[^/]+");
            last = seg.end();
        }
        regex.append(Pattern.quote(pattern.substring(last)));
        return Pattern.compile(regex.toString());
    }

    public String getMethod() {
        return method;
    }

    public String getPathPattern() {
        return pathPattern;
    }

    public String getReason() {
        return reason;
    }

    
    public static boolean isPublic(String requestMethod, String requestPath) {
        for (PublicEndpointRegistry entry : values()) {
            if (entry.matches(requestMethod, requestPath)) {
                return true;
            }
        }
        return false;
    }

    private boolean matches(String requestMethod, String requestPath) {
        if (!"*".equals(method) && !method.equals(requestMethod)) {
            return false;
        }
        if (compiled == null) {
            String prefix = pathPattern.substring(0, pathPattern.length() - 3);
            return requestPath.startsWith(prefix + "/");
        }
        return compiled.matcher(requestPath).matches();
    }
}
