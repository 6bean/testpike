-- Table-atomic chunking switch for the markdown chunk splitter:
-- on (factory default) a pipe table and a ``` fenced block are never cut mid row or
-- mid line inside one chunk; an over-budget table shards by whole data rows with an
-- automatic header-row copy in front of each shard. Off restores the previous
-- character-level split unchanged, so the row is a real rollback channel. Applies to
-- freshly uploaded or re-extracted documents only; stored chunks keep their content.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.doc.table-atomic.enabled', '1', '系统', 'bool', 0,
     '表格与代码块切片开关（默认开。开启时文档中的表格、代码块不会被从中间切断，超长表格按行分片且每片自动带上表头；关闭后恢复旧的逐字切分规则。保存即生效，无需重启；只影响此后新上传或重新提取的文档，已入库分块内容不变）')
ON CONFLICT (config_key) DO NOTHING;
