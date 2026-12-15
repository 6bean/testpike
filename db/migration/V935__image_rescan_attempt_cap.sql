-- Rescan attempt accounting on picture rows (semantic sweep chronic-cost guard).
-- Pictures whose best candidate stays below the queue floor never book a
-- semantic ledger row, so the old candidate doors kept re-listing them and
-- every five-minute sweep re-spent one embedding per picture forever. The
-- sweep now reports one attempt per processed picture (or per still-pending
-- picture when a whole document leg failed) and both read doors stop serving
-- rows at or above the cap; raising the hot key returns them immediately.
ALTER TABLE tp_document_image
    ADD COLUMN IF NOT EXISTS rescan_attempts INT NOT NULL DEFAULT 0;

COMMENT ON COLUMN tp_document_image.rescan_attempts IS 'Semantic rescan sweeps that already spent a matching attempt on this picture; at or above doc.image.rescan-attempt-cap the picture leaves the rescan candidate and pending-target doors (bounded retry, not a permanent ban — the cap is a hot key).';

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('doc.image.rescan-attempt-cap', '12', '系统', 'int', 0, '图文语义重扫中单张原型图的最大尝试轮数；达到上限的图片暂时不再进入重扫候选，调大该值可立即恢复重试，保存后生效')
ON CONFLICT (config_key) DO NOTHING;
