-- Converges PACK env placeholders regenerated after V840: the built-in fallback
-- prompt in the generation service kept teaching the retired "PACK" key until the
-- same batch as this migration, so scripts generated between the V840 replay and
-- that fix carry an env.PACK placeholder with zero resolution points (the executor
-- never resolved PACK and the save gate now refuses the head).
--
-- Idempotency contract (the upgrade command may be replayed on the same database):
--   * the conditional guard rewrites only rows that still hold the key, so a
--     replay after convergence writes zero rows
--   * only the dead env key is dropped; every script row and every other env
--     key stays byte-identical (lossless-upgrade contract)
UPDATE tp_script
   SET action_json = jsonb_set(action_json, '{env}', (action_json -> 'env') - 'PACK')
 WHERE action_json IS NOT NULL
   AND jsonb_typeof(action_json -> 'env') = 'object'
   AND (action_json -> 'env') ? 'PACK';
