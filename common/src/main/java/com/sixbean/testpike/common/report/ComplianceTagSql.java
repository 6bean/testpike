package com.sixbean.testpike.common.report;

/**
 * SQL fragments shared by the compliance framework tag calibers.
 *
 * <p>Framework entries live in the tag dictionary under the compliance
 * namespace and are shared by every project through the system bucket; case
 * links live in {@code tp_case_tag}. Two calibers read the same scoped case
 * set (the per-entry distribution and the coverage rate), so the scope
 * predicate is defined once here and composed into each template instead of
 * being copied between them.
 */
public final class ComplianceTagSql {

    /** Compliance namespace in tp_tag_dict (1 = project business tags). */
    public static final int NAMESPACE_COMPLIANCE = 2;

    /** CTE body listing the in-scope live test case ids. */
    public static final String SCOPED_CASES = """
            SELECT c.id FROM tp_test_case c
             WHERE c.deleted = 0 AND c.status <> 9
               AND (:projectId::bigint IS NULL OR c.project_id = :projectId)
               AND (:projectIds::bigint[] IS NULL OR c.project_id = ANY(:projectIds::bigint[]))
            """;

    /** In-scope cases carrying at least one compliance framework tag. */
    public static final String TAGGED_CASES = """
            SELECT DISTINCT ct.case_id FROM tp_case_tag ct
              JOIN tp_tag_dict td ON td.id = ct.tag_id
             WHERE td.namespace = %d
               AND ct.case_id IN (SELECT id FROM scoped)
            """.formatted(NAMESPACE_COMPLIANCE);

    /** In-scope cases with no compliance framework tag at all. */
    public static final String UNTAGGED_CASES = """
            SELECT s.id FROM scoped s
             WHERE NOT EXISTS (
                   SELECT 1 FROM tp_case_tag ct
                     JOIN tp_tag_dict td ON td.id = ct.tag_id AND td.namespace = %d
                    WHERE ct.case_id = s.id)
            """.formatted(NAMESPACE_COMPLIANCE);

    private ComplianceTagSql() {
    }
}
