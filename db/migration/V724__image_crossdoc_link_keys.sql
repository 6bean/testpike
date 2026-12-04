-- Cross-document image-text linkage (second-round extension of the prototype
-- multimodal ruling): two hot-reload keys drive the ledger's stratified
-- booking door. Factory defaults: feature on, direct-link at similarity 0.75.
-- Same-document embedded-picture matching stays queue-only and byte-identical.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('doc.image.crossdoc.enabled', 'true', '系统', 'bool', 0,
 '是否允许原型图挂接到同一文档集内（未使用文档集时为同项目）其它文档的章节；关闭后仅图片所属文档内部继续匹配，同文档内嵌图的挂接不受影响，保存后立即生效'),
('doc.image.link-direct-threshold', '0.75', '系统', 'string', 0,
 '跨文档图文挂接自动生效的置信度下限（0~1）；达到该值的候选直接挂接，介于它与确认队列下限之间时进入「图文确认队列」等待一键确认，低于队列下限不会入账，保存后立即生效')
ON CONFLICT (config_key) DO NOTHING;
