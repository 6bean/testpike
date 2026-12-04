package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.common.exception.ValidationException;

/**
 * Single source for the eval-set scope guard shared by run listing and target
 * comparison: both faces circle runs by "eval-set name + version", so the two
 * refusals and their dictionary keys live here once. The legacy sentence stays
 * as fallback; the key travels with the exception for locale rendering.
 */
public final class JudgeEvalSetScope {

    private JudgeEvalSetScope() {
    }

    public static void require(String evalsetName, Integer evalsetVersion) {
        if (evalsetName == null || evalsetName.isBlank()) {
            throw new ValidationException("评测集名不能为空（对比按「评测集名 + 版本」圈定运行范围）")  // no-cjk-keep: user-facing message
                    .withMessageKey("judge.run.list_evalset_required");
        }
        if (evalsetVersion == null) {
            throw new ValidationException("评测集版本不能为空（同名的不同版本样本不同，不能混在一起比较）")  // no-cjk-keep: user-facing message
                    .withMessageKey("judge.run.list_version_required");
        }
    }
}
