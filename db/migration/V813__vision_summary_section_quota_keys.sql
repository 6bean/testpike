-- Prototype summary card quotas, three keys. A single whole-card tail cut
-- used to drop every later section without a trace; the requirement
-- annotation lines sit last and are often the only carrier of the fact. The
-- card is now cut section by section: each section announces its own cut, the
-- annotation section rides its own wider quota that the total cap never takes
-- away, and whatever the total cap still has to give up is named on the card.
-- Idempotent replay: a missing row gets the factory default, an existing row
-- (a user who tuned the value) is never overwritten; the conditional update
-- rewrites only the retired 4000 default so an installation that already
-- carries it converges without touching a hand-tuned value.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.doc.image.summary-max-chars', '12000', '系统', 'int', 0,
     '原型图摘要卡总字符上限（默认 12000；超出时先按节截断、再按顺序略去后段小节，卡内点名已略去的小节，不静默丢弃）'),
    ('ai.doc.image.summary.section-max-chars', '2000', '系统', 'int', 0,
     '摘要卡单节字符上限（默认 2000；超限时本节内标注已截断并给出保留字数，其余小节不受影响）'),
    ('ai.doc.image.summary.annotation-max-chars', '6000', '系统', 'int', 0,
     '摘要卡需求标注节字符上限（默认 6000；标注是需求唯一载体，单独配额且不随总上限略去）')
ON CONFLICT (config_key) DO NOTHING;

UPDATE tp_sys_config
   SET config_value = '12000'
 WHERE config_key = 'ai.doc.image.summary-max-chars'
   AND config_value = '4000';
