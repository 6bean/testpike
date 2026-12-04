package com.sixbean.testpike.core.script.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A code-generated script that breaks the team style contract must be refused
 * with the dictionary key plus the violation detail.
 */
class ScriptStyleGateRefusalKeysTest {

    private static final String VIOLATING = """
            {"version":"v2","setup":[],
             "steps":[
               {"action":"wait","ms":3000},
               {"action":"click","target":{"css":"div.list > ul > li:nth-child(3)","chain":["css"]}}
             ]}""";

    @Test
    void styleViolationCarriesStableKeyAndDetail() {
        ConfigCacheHolder holder = new ConfigCacheHolder();
        holder.put("script.style-gate.enabled", "1");
        ScriptStyleGate gate = new ScriptStyleGate(new SystemConfigReader(holder));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> gate.check(2, VIOLATING));

        assertEquals("script.style.violations", refusal.getMessageKey());
        Object[] params = refusal.getParams();
        assertEquals(1, params.length);
        assertTrue(params[0].toString().contains("第 2 步"),
                "violation detail lost the step number: " + params[0]);
    }
}
