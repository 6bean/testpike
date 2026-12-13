-- Retire the exec.net-assert.enabled switch (R87-A debt): net.assert hits always
-- decide the step outcome, so the toggle row is removed from the shipped baseline.
DELETE FROM tp_sys_config WHERE config_key='exec.net-assert.enabled';
