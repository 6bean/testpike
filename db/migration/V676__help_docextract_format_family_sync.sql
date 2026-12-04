-- Sync the requirement-extraction help chapter with the formats the upload
-- chain actually accepts now (office converters landed with the same batch).
-- Anchor rows never name the forbidden legacy family, so every replace below
-- stays idempotent on replay.
UPDATE tp_help_doc
SET body_md = replace(
      replace(
        replace(
          body_md,
          '上传 PRD、Word、PDF 或 Markdown，系统沿章节结构自动切段',
          '上传 Word（.docx）、Excel（.xlsx）、PPT（.pptx）、PDF 或 Markdown，系统沿章节结构自动切段'),
      '- 上传文档：仅支持 PRD/Word/PDF/Markdown，单文件上限 50MB，当场校验格式与大小。',
      '- 上传文档：支持 .md/.markdown、.pdf、.docx、.xlsx、.pptx，单文件上限 50MB，当场校验格式、伪装与大小；老 .doc/.xls/.ppt 会被拒绝，另存为新格式即可再传。'),
    '格式不在允许清单（仅 PRD/Word/PDF/Markdown）',
    '格式不在允许清单（.md/.markdown/.pdf/.docx/.xlsx/.pptx；老 .doc/.xls/.ppt 先另存）'),
    updated_at = now()
WHERE domain_code = 'F' AND title LIKE '上传文档，自动提取需求点%';
