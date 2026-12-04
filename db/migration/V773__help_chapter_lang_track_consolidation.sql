-- Help chapter language-code consolidation. The chapter language column keeps a
-- lowercase primary language tag (V738 comment: such as zh/en) and every reader
-- uses 'en': the console sends lang=en for the English UI (getContentLang) and
-- the bilingual quality gate pairs the zh chapters against 'en'. Earlier seeds
-- wrote 'en-us' for 29 English chapters, so those chapters were visible to
-- neither the English console nor the pairing check; one of them (F/1) also
-- collided with a later 'en' chapter authored for the same page.
--
-- Replay-safe: each statement only matches the legacy shape, so a second run
-- changes nothing.
--   1. Drop the superseded 'en-us' row where an 'en' chapter already exists
--      (F/1: the 'en' chapter authored with the document-batch-upload section
--      is the newer, longer text).
--   2. Move every remaining 'en-us' chapter onto the 'en' track.
--   3. Align the F/1 'en' chapter version with the zh source version so the
--      pair-version check reads one number per chapter pair.
DELETE FROM tp_help_doc legacy
 WHERE legacy.lang = 'en-us'
   AND EXISTS (SELECT 1 FROM tp_help_doc twin
                WHERE twin.domain_code = legacy.domain_code
                  AND twin.sort_no = legacy.sort_no
                  AND twin.lang = 'en');

UPDATE tp_help_doc SET lang = 'en' WHERE lang = 'en-us';

UPDATE tp_help_doc SET version = (SELECT z.version FROM tp_help_doc z
                                   WHERE z.domain_code = 'F' AND z.sort_no = 1 AND z.lang = 'zh')
 WHERE domain_code = 'F' AND sort_no = 1 AND lang = 'en';
