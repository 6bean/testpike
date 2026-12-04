-- Step bodies used to carry internal narration and ledger codes (doc:identifier, chunkIds,
-- requirement numbers, evidence clauses). Those belong to the anchor field, not to the wording a
-- tester reads or an executor replays. The generator now stops producing them
-- (StepBodyContract.BLOCK) and the landing point strips residue (StepBodyContract.clean); this
-- migration clears the rows written before that guard existed.
--
-- Judgement mirrors StepBodyContract one-to-one: LEDGER_CODE, EVIDENCE_PAREN, EVIDENCE_BRACKET_REF,
-- EVIDENCE_TAIL, NOTE_CLAUSE and the same tidy pass. Only rows that still match are touched, so a
-- second run writes nothing, and a description that would shrink below a readable body keeps its
-- original bytes instead of being emptied.
WITH jp AS (
    SELECT '[（(][^（）()]*?(依据|来源|覆盖验收标准|用于界定|注[:：]|说明[:：]|doc\s*:|chunkIds?\s*=|storyId\s*=|requirementId\s*=)[^（）()]*[）)]'::text AS paren,
           '[；;，,]?\s*依据\s*\[[^]]*\][^。；;]*'::text AS bref,
           '[；;，,]?\s*依据\s*[：:][^；;。]*'::text AS trail,
           '[；;。]?\s*(注|说明)\s*[：:][^。；;]*'::text AS note,
           'doc\s*:\s*\d+|chunkIds?\s*=\s*\[[^]]*\]|chunk\s?\d{3,}|requirementId\s*=\s*\d+|storyId\s*=\s*\d+|\[C\d+\]|需求\s*(id|号|点号)?\s*[=＝:：]?\s*\d{3,}'::text AS code
), picked AS (
    SELECT s.id, s.description
    FROM tp_case_step s CROSS JOIN jp
    WHERE s.description ~ jp.paren
       OR s.description ~ jp.bref
       OR s.description ~ jp.trail
       OR s.description ~ jp.note
       OR s.description ~ jp.code
), s1 AS (
    SELECT p.id, p.description, regexp_replace(p.description, jp.paren, '', 'g') AS a1
    FROM picked p CROSS JOIN jp
), s2 AS (
    SELECT s1.id, s1.description,
           regexp_replace(
               regexp_replace(
                   regexp_replace(
                       regexp_replace(s1.a1, jp.bref, '', 'g'),
                       jp.trail, '', 'g'),
                   jp.note, '', 'g'),
               jp.code, '', 'g') AS a2
    FROM s1 CROSS JOIN jp
), s3 AS (
    SELECT id, description,
           trim(regexp_replace(
               regexp_replace(
                   regexp_replace(
                       regexp_replace(
                           trim(regexp_replace(a2, '[ \t]{2,}', ' ', 'g')),
                           '（）', '', 'g'),
                       '\(\)', '', 'g'),
                   '\s*，\s*。', '。', 'g'),
               '([，,；;]){2,}', '\1', 'g')) AS a3
    FROM s2
), cleanup AS (
    SELECT id, description, trim(regexp_replace(a3, '[，,；;、:：]+$', '', 'g')) AS after_text
    FROM s3
)
UPDATE tp_case_step s
SET description = c.after_text
FROM cleanup c
WHERE s.id = c.id
  AND length(btrim(c.after_text)) >= 6
  AND c.after_text <> s.description;
