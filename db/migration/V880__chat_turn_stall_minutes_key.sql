-- Chat turn stall window: idle guard for abandoned streaming turns.
--
-- Why this key exists:
--   A dialog turn rides tp_ai_chat_message.status='streaming' until the
--   client closes or aborts it. When the stream dies mid-flight (tab closed,
--   service restart, killed upstream call) nobody settles the row, and the
--   live ledger accumulated 1553 hung turns over three months. The stall
--   sweeper seals turns whose last frame (or own created_at when no frame
--   landed) is idle past this window: questions close as done, answers abort
--   keeping the partial body exactly as the user watched it.
--
--   Factory default 30 minutes stays far above any healthy single answer
--   stream (frames keep arriving while the provider is talking), so an
--   in-flight turn is never swept. Values <= 0 refuse the sweep instead of
--   sealing every open conversation.
--
-- Idempotent via ON CONFLICT DO NOTHING (re-run safe).
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.
-- Usage: docker exec -i -e PGPASSWORD="$DB_PASSWORD" testpike-postgres psql -U "$DB_USERNAME" -d testpike -f - < this file

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.chat.turn-stall-minutes', '30', '系统', 'int', 0,
     '对话回合停滞判定窗口（分钟，默认 30；超过该时长没有新帧的未闭合回合自动收尾——提问行记为完成，回答保留已生成的部分内容记为已停止；数值小于等于 0 时本轮不做任何收尾）')
ON CONFLICT (config_key) DO NOTHING;
