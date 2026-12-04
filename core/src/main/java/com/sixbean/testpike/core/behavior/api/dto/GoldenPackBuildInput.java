package com.sixbean.testpike.core.behavior.api.dto;

/**
 * Request body for building one golden annotation pack version.
 *
 * @param projectId project segment whose live entries are pinned
 * @param packName human-named pack; rebuilds of the same name append versions
 * @param note optional operator remark
 */
public record GoldenPackBuildInput(Long projectId, String packName, String note) {
}
