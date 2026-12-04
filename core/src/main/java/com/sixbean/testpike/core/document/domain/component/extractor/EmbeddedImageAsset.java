package com.sixbean.testpike.core.document.domain.component.extractor;

/**
 * One unique picture harvested from the body flow of an office document.
 * The content bytes are carried so the dispatch step can store the asset and
 * hand it to the existing single-image transcription channel without ever
 * re-opening the package (R40: one read path per upload).
 *
 * @param fileName      name reported by the package part, never blank
 * @param mediaType     normalized extension token from the shared file-type set
 * @param sha256        lowercase hex digest of {@code content} — the dedupe key
 * @param byteSize      size of {@code content} in bytes (gate input, not a copy)
 * @param pageNo        best-effort page: {@code 1 +} explicit page-break marks
 *                      counted before this anchor (Word stores no reflowable
 *                      pagination, so this is an estimate, never null)
 * @param paraIndex     zero-based ordinal of the body-flow paragraph that
 *                      hosts the picture (table cells keep counting)
 * @param anchorHeading nearest preceding heading text, {@code null} before the
 *                      first heading
 * @param content       raw picture bytes (first reference wins after dedupe)
 */
public record EmbeddedImageAsset(
        String fileName,
        String mediaType,
        String sha256,
        int byteSize,
        Integer pageNo,
        int paraIndex,
        String anchorHeading,
        byte[] content) {
}
