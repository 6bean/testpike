-- Keyed refusal contract for the trigger ledger. The list screen renders the
-- localized sentence from (message_key, message_params); message keeps the
-- readable fallback for legacy rows and for failures that carry no key.
-- Both columns are nullable, so existing ledger rows stay valid.
ALTER TABLE tp_schedule_fire ADD COLUMN IF NOT EXISTS message_key varchar(128);
ALTER TABLE tp_schedule_fire ADD COLUMN IF NOT EXISTS message_params text;
