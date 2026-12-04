-- Factory keys for the scanned-PDF raster transcription route. A PDF whose
-- text layer is near-empty rides the async transcription channel instead of
-- being rejected inside the upload request; these three keys decide the
-- judgment threshold, the page cap and the master switch. All hot-reload:
-- editing the value on the system-config page takes effect on save.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.doc.scanned-pdf-raster.enabled', 'true', '系统', 'bool', 0,
     '图片版 PDF 自动栅格转录开关（默认开：文字层近空的 PDF 自动逐页转图后机器转录并继续提取，无需重新上传；关闭后此类文件按原提示被拒绝；保存即生效，无需重启）'),
    ('ai.doc.pdf.textless-ratio', '0.05', '系统', 'string', 0,
     '图片版 PDF 判定的有效文字密度下限（默认 0.05，允许 0~1：每页有效字符低于 1000×该值（约 50 字）即判定为图片版并走栅格转录；值调大更容易判为图片版；保存即生效，无需重启）'),
    ('ai.doc.pdf.raster-max-pages', '100', '系统', 'int', 0,
     '图片版 PDF 单次栅格转录的最大页数（默认 100；超过该页数将被拒绝并提示实际页数与上限，可在此调整更大值后重新上传；保存即生效，无需重启）')
ON CONFLICT (config_key) DO NOTHING;
