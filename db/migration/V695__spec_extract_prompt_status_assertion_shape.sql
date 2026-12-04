-- Fix the status-assertion example inside the published spec-extraction
-- prompt template. The seeded contract taught the model
-- {"type":"status","expected":"200"} while the apply-side validator accepts
-- only {"expect": <integer 100..599>}, so one-click writes from an
-- AI-extracted preview were refused with 40001. The replacement targets only
-- the stale example literal: operator rephrasing elsewhere in the same row
-- stays untouched, and rows already carrying the canonical example match zero
-- replacements and are left as-is.
UPDATE tp_prompt_template
SET content = replace(content,
        '"assertionsJson":[{"type":"status","expected":"200"}]',
        '"assertionsJson":[{"type":"status","expect":200}]'),
    updated_at = now()
WHERE name = 'spec-extract-directives'
  AND domain = 'spec-extract'
  AND content LIKE '%{"type":"status","expected":"200"}%';
