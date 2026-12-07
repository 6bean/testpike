-- Widen the tp_api_spec format domain so request-material imports can persist
-- parsed captures. The material parser (HAR / curl / Postman collection) writes
-- specs with these format tags through the same contract-version core as
-- OpenAPI documents, while the original CHECK from the table-creation migration
-- only allowed the two OpenAPI tags and rejected every imported row.
-- Lossless upgrade: the value domain is widened, no stored value is rewritten.
ALTER TABLE tp_api_spec DROP CONSTRAINT IF EXISTS ck_api_spec_format;
ALTER TABLE tp_api_spec ADD CONSTRAINT ck_api_spec_format CHECK (
    spec_format IN ('openapi3-json', 'openapi3-yaml', 'har', 'curl', 'postman-collection')
);

COMMENT ON CONSTRAINT ck_api_spec_format ON tp_api_spec IS
    'Allowed spec formats: OpenAPI documents plus imported request materials (HAR, curl, Postman collection).';

-- Same story on the change-analysis queue: an imported material version with a
-- non-empty endpoint diff lands one queue row whose detected_source is the
-- import door itself ('material'), previously not in the value domain — the
-- constraint aborts the whole transaction, so the guarded queue warning could
-- never actually degrade gracefully on this path.
ALTER TABLE tp_api_spec_change_analysis DROP CONSTRAINT IF EXISTS ck_spec_change_analysis_source;
ALTER TABLE tp_api_spec_change_analysis ADD CONSTRAINT ck_spec_change_analysis_source
    CHECK (detected_source IN ('upload', 'fetch', 'poll', 'program', 'material'));
COMMENT ON COLUMN tp_api_spec_change_analysis.detected_source IS
    'upload | fetch | poll | program | material (which entry point landed this version; material = request-capture import door, T775)';
