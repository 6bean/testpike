-- Migration: align the English help track's version label with the Chinese
-- source revision it was translated from.
--
-- Two evaluation-domain chapters were translated after their Chinese source
-- reached 3.02 and 2.40, but the English rows kept older ladder values
-- (3.00 / 3.04). Readers and the bilingual sync judgement then see a pair
-- where only one side moved. The Chinese track is the authoritative revision,
-- so the English rows adopt its version label; chapter bodies are untouched.
--
-- Replay is convergent: the WHERE guard compares the two labels, so a second
-- run updates nothing.

UPDATE tp_help_doc AS en
SET version = zh.version
FROM tp_help_doc AS zh
WHERE en.domain_code = zh.domain_code
  AND en.sort_no = zh.sort_no
  AND en.domain_code = 'Y'
  AND en.sort_no IN (2, 3)
  AND en.lang = 'en'
  AND zh.lang = 'zh'
  AND en.version IS DISTINCT FROM zh.version;
