-- Retire the release.production.dual-review switch (R87-A debt): production-declared
-- upgrade plans always carry the window + second-person review gate, so the toggle
-- row is removed from the shipped baseline.
DELETE FROM tp_sys_config WHERE config_key='release.production.dual-review';
