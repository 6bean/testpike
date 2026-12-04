package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.cluster.api.dto.ReleaseManifestInfo;
import com.sixbean.testpike.core.cluster.domain.service.ReleaseManifestService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A node agent outside the supported protocol range must be refused with the
 * dictionary key plus the agent name, its version and the supported range.
 */
class ExecutorProtocolCompatRefusalKeysTest {

    @Test
    void incompatibleAgentCarriesStableKey() {
        ReleaseManifestService manifestService = mock(ReleaseManifestService.class);
        ReleaseManifestInfo latest = new ReleaseManifestInfo(1L, "3.0.0", null, null,
                "2.0.0", "3.0.0", null, "manual", null, null, null, null);
        when(manifestService.latest()).thenReturn(latest);
        ExecutorProtocolCompatGate gate = new ExecutorProtocolCompatGate(manifestService,
                mock(VersionUnsupportedAlerter.class));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> gate.assertRegisterAllowed("node-alpha", "1.0.0"));

        assertEquals("exec.compat.incompatible", refusal.getMessageKey());
        Object[] params = refusal.getParams();
        assertEquals(3, params.length);
        assertEquals("node-alpha", params[0]);
        assertEquals("1.0.0", params[1]);
        assertEquals("2.0.0~3.0.0", params[2]);
    }
}
