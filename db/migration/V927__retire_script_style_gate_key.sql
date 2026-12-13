-- Retire the script style gate enable switch (R87-C): the style contract is a
-- shared team standard, and an off state let generated scripts break it,
-- forcing every downstream reader to guess. The save gate (core) and the
-- generation posture ring (ai-service) are now unconditional for codegen
-- sources; the config row and its system-settings card go away with it.
DELETE FROM tp_sys_config WHERE config_key = 'script.style-gate.enabled';
