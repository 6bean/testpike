-- Gap-batch face of the extraction coverage reconcile loop: one supplement
-- ask carries at most N uncovered blocks, and the total round ceiling only
-- rises when the book needs more than one batch. Live run of 2026-12-03 had
-- 298 uncovered blocks in a single ask; the draft came back malformed and the
-- whole book stayed open.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.doc.extract-reconcile-batch-chunks', '12', '系统', 'int', 0,
     '单轮补提携带的未覆盖分块数上限（默认 12，允许 0~64；填 0 表示不限制、整批一起提问）。提取完成后系统只针对没有被任何需求点引用的分块再次提取，这里限制每一次补提最多携带多少个分块：分块很多时分批提问，避免一次提问过大导致返回内容不完整；取值越大单次补提覆盖越快，但一次回答越长越容易超时。改值下次提取即时生效，无需重启'),
    ('ai.doc.extract-reconcile-max-rounds', '24', '系统', 'int', 0,
     '分批补提的总轮数上限（默认 24，允许 1~48）。未覆盖分块超过单轮上限时会分批补提，这里限制整次提取最多跑多少轮：调大覆盖更全但消耗的模型用量更多；填写的补提轮数（ai.doc.extract-reconcile-rounds）仍是最少轮数。改值下次提取即时生效，无需重启')
ON CONFLICT (config_key) DO NOTHING;
