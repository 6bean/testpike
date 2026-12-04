package com.sixbean.testpike.admin.llmconfig.api.dto;

/**
 * Admin mirror of the golden pack build request.
 * The pack pins the project's live in-scope entries as the next append-only
 * version; rebuilding the same name never rewrites an older version.
 *
 * @param projectId project segment whose live entries are pinned
 * @param packName human-named pack; rebuilds of the same name append versions
 * @param note optional operator remark
 */
public record GoldenPackBuildInput(Long projectId, String packName, String note) {
}
