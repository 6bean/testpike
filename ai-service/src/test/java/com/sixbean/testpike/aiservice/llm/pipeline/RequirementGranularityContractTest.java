package com.sixbean.testpike.aiservice.llm.pipeline;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract for the granularity clause block: the requirement face carries the
 * five-way split plus the atomic criterion plus the pending-placeholder guard;
 * the other five faces trim the requirement-only split and keep the atomic
 * criterion; the face tag re-hashes the cache key so editing one face never
 * pins items produced under another face.
 */
class RequirementGranularityContractTest {

    @Test
    void requirementFaceCarriesTheFiveWaySplitAndAtomicCriterionAndPendingGuard() {
        String block = RequirementGranularityContract.block(RequirementGranularityContract.Face.REQUIREMENT);

        for (String clause : RequirementGranularityContract.REQUIREMENT_CLAUSES) {
            assertTrue(block.contains(clause), "clause missing from block: " + clause);
        }
        assertTrue(block.contains("业务行为"), "five-way split must name business behaviour");
        assertTrue(block.contains("规则约束"), "five-way split must name rule constraints");
        assertTrue(block.contains("非功能约束"), "five-way split must name non-functional constraints");
        assertTrue(block.contains("界面元素"), "control existence/copy must move to the element library");
        assertTrue(block.contains("数据项定义"), "field length/dictionary must move to the field dictionary");
        assertTrue(block.contains("元信息"), "document meta paragraphs must not yield requirement points");
        assertTrue(block.contains("40"), "acceptance length lower bound rides the clause");
        assertTrue(block.contains("300"), "acceptance length upper bound rides the clause");
        assertTrue(block.contains("待确认"), "pending placeholder must be refused as acceptance text");
    }

    @Test
    void otherFacesTrimTheRequirementOnlySplitAndKeepTheAtomicCriterion() {
        String requirementBlock =
                RequirementGranularityContract.block(RequirementGranularityContract.Face.REQUIREMENT);

        for (RequirementGranularityContract.Face face : List.of(
                RequirementGranularityContract.Face.CONTRACT,
                RequirementGranularityContract.Face.QUESTION,
                RequirementGranularityContract.Face.SCENARIO,
                RequirementGranularityContract.Face.MOCK,
                RequirementGranularityContract.Face.DICTIONARY)) {
            String trimmed = RequirementGranularityContract.block(face);

            assertTrue(trimmed.startsWith("【产出粒度】"), face + " block must open with the shared header");
            assertNotEquals(requirementBlock, trimmed, face + " must trim the requirement-only clauses");
            assertFalse(trimmed.contains("界面元素"), face + " must not carry the asset-transfer clause");
            assertTrue(trimmed.contains(RequirementGranularityContract.CLAUSE_ATOMIC_JUDGEMENT),
                    face + " keeps the atomic criterion");
            assertTrue(trimmed.contains(RequirementGranularityContract.CLAUSE_PENDING_NOT_STORED),
                    face + " keeps the pending-placeholder guard");
        }
    }

    @Test
    void fingerprintFollowsTheFaceSoEditingOneFaceReburnsOnlyItsOwnCaches() {
        String requirementTag = RequirementGranularityContract.fingerprint(
                RequirementGranularityContract.Face.REQUIREMENT);

        assertTrue(requirementTag.matches("[0-9a-f]{12}"), "face tag stays 12 hex chars: " + requirementTag);
        assertEquals(requirementTag, RequirementGranularityContract.fingerprint(
                RequirementGranularityContract.Face.REQUIREMENT), "same face is stable");
        assertNotEquals(requirementTag, RequirementGranularityContract.fingerprint(
                RequirementGranularityContract.Face.CONTRACT), "different faces never share a tag");
    }
}
