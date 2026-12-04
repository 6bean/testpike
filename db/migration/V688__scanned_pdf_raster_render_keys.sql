-- Render-side keys for the scanned-PDF raster transcription leg. The routing
-- gate decides WHICH pdfs ride the channel; these two decide HOW each
-- page is rasterized: render density and the original-file fetch gate. Both
-- are hot-reload: editing the value on the system-config page takes effect on
-- the next transcription run, no restart.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.doc.pdf.raster-dpi', '150', '系统', 'int', 0,
     '图片版 PDF 逐页栅格化的渲染精度（默认 150 DPI，允许 72~400：值越大字迹越清晰、单页转录耗时与调用体积越高；超出允许区间按边界值执行；保存即生效，无需重启）'),
    ('ai.doc.pdf.raster-max-mb', '50', '系统', 'int', 0,
     '图片版 PDF 栅格转录读取原件的大小上限（默认 50 MB，允许 1~500：超过该值的原件会被拒绝并提示失败原因，可在此调大上限后重新上传；保存即生效，无需重启）')
ON CONFLICT (config_key) DO NOTHING;
