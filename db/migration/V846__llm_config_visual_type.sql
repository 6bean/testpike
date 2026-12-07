-- Adds a vision slot to the model catalogue enumeration so visual models are managed
-- on the model access page like generation and embedding models, instead of living in
-- the free-form system keys ai.vision.model / ai.classify.model.
--
-- Idempotency contract (the upgrade command may be replayed on the same database):
--   * constraint and index statements are DROP IF EXISTS / CREATE IF NOT EXISTS, so a
--     replay leaves the same single definition in place
--   * the transplant only runs when the legacy key holds a non-blank value AND no
--     type=3 row exists yet, so a replay adds no second visual row
--   * the legacy keys stay readable here: their retirement ships together with the
--     data-source switch, so no replayed version ever leaves a reader without a key
--   * no user-edited row is ever overwritten: an existing visual row wins over the
--     import (the operator's own catalogue entry is the authority)

ALTER TABLE tp_llm_config DROP CONSTRAINT IF EXISTS ck_llm_config_model_type;
ALTER TABLE tp_llm_config ADD CONSTRAINT ck_llm_config_model_type CHECK (model_type IN (1, 2, 3));

-- The default flag is unique per model type, so a visual default cannot displace the
-- generation default and vice versa.
CREATE UNIQUE INDEX IF NOT EXISTS uk_llm_default_vis
    ON tp_llm_config (model_type) WHERE is_default = 1 AND model_type = 3;

-- Import the previously configured visual model name as a type=3 default row. The
-- endpoint and credential are inherited from the generation default row because that
-- is the pair visual traffic already used at runtime (the visual calls borrowed the
-- generation route); when no generation default exists base_url stays NULL and the row
-- falls back to the installation bootstrap endpoint channel, which is the same
-- behaviour a freshly created catalogue row has.
INSERT INTO tp_llm_config (name, provider, model_name, api_key, base_url, status,
                           is_default, description, prompt_limit_tokens, tokenizer_family,
                           model_type, embedding_dimension)
SELECT 'Visual model import',
       COALESCE(src.provider, 'openai-compatible'),
       src.model_name,
       src.api_key,
       src.base_url,
       1,
       1,
       'Created by upgrade from the retired setting ai.vision.model; set the endpoint, credential and token profile here.',
       1048576,
       'auto',
       3,
       NULL
FROM (
    SELECT TRIM(k.config_value) AS model_name,
           g.provider AS provider,
           g.api_key AS api_key,
           g.base_url AS base_url
    FROM tp_sys_config k
    LEFT JOIN tp_llm_config g ON g.model_type = 1 AND g.is_default = 1
    WHERE k.config_key = 'ai.vision.model'
      AND k.config_value IS NOT NULL
      AND TRIM(k.config_value) <> ''
) src
WHERE NOT EXISTS (SELECT 1 FROM tp_llm_config v WHERE v.model_type = 3)
  AND NOT EXISTS (SELECT 1 FROM tp_llm_config n WHERE n.name = 'Visual model import');

COMMENT ON COLUMN tp_llm_config.model_type IS
    'Model family: 1 = generation, 2 = embedding, 3 = vision (is_default is unique per family)';
