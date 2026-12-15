-- Replay the shipped factory default for the dialog first-frame transport budget.
--
-- Why this file exists:
--   L3 and vision verification tooling used to restore the retired factory
--   literal 5 instead of the value it found at entry, so live databases
--   carried a first-frame budget below the measured provider
--   time-to-first-token (13s on this deployment). At that value the admin SSE
--   pump fabricated timeouts the frame ledger disproves: dialog answers
--   closed with an honest-looking error before the first token arrived.
--   The seed row (V296) and the earlier convergence replay (V505) both ship
--   30; only tool-contaminated rows drifted back to 5.
--   Legacy default only: a row carrying any other (operator-set) value stays
--   untouched, and the guarded predicate makes re-running this file a no-op
--   once the row has converged.
UPDATE tp_sys_config
SET config_value = '30'
WHERE config_key = 'ai.chat.first-frame-budget-seconds'
  AND config_value = '5';
