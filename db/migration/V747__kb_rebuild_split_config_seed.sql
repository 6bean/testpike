INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('kb.rebuild.auto-split', 'true', '知识库', 'bool', 0, '重建/对账遇到超出向量模型单文档上限的台账行时自动按 token 预算拆分为多块再向量化（true=开，false=退回跳过并点名上报，无需重启）'),
('kb.rebuild.chunk-max-tokens', '7000', '知识库', 'int', 0, '超限台账行拆分的单块 token 预算（默认 7000，允许 512~8000；越界回退默认值。向量服务单文档硬上限 8191，预算留安全边距）'),
('kb.rebuild.chunk-overlap-tokens', '0', '知识库', 'int', 0, '拆分块与相邻块之间的重叠 token 数（默认 0=不重叠，允许 0~1024；重叠会重复存储边界文本，一般无需开启）'),
('kb.search.max-chunks-per-doc', '2', '知识库', 'int', 0, '单次知识库检索结果中同一文档最多保留的分块数（默认 2，允许 1~20；防止单篇大文档的多个分块挤占全部结果位）')
ON CONFLICT (config_key) DO NOTHING;
