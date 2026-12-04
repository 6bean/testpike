package com.sixbean.testpike.aiservice.security.redteam.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import org.springframework.stereotype.Component;

/**
 * Single gate for the optional target-application red-team scan. Scanning
 * pushes adversarial samples at a foreign application endpoint, so the point
 * ships closed and an operator must open it explicitly before the platform
 * sends anything out.
 *
 * <p>Only an explicit on-row opens the gate; a missing, blank or mistyped row
 * keeps it closed, so a dirty config value can never switch an outbound scan
 * on by accident. The refusal names both guidance elements — the literal
 * settings path and the literal key — so the operator sees exactly where to
 * act instead of a generic "feature disabled". The row is read fresh per call
 * (hot update, no cache).
 */
@Component
public class AppScanSwitchGate {

    /** The one key guarding every outbound scan of a target application. */
    public static final String SWITCH_KEY = "ai.security.app-scan.enabled";

    private final CoreGateway coreGateway;

    public AppScanSwitchGate(CoreGateway coreGateway) {
        this.coreGateway = coreGateway;
    }

    /** Whether the scan point is currently open (read live = hot-updatable). */
    public boolean isOpen() {
        return SysConfigBooleans.on(coreGateway.getSysConfig(SWITCH_KEY));
    }

    /**
     * Refuse with FORBIDDEN unless the switch is open. An unreachable core
     * read also keeps the scan closed — the absent value degrades to "off"
     * through the shared boolean reader, never to "send packets anyway".
     */
    public void requireOpen() {
        if (!isOpen()) {
            throw new ServiceException(DenialGuidanceFrame.switchClosed(
                    "被测应用红队扫描", SWITCH_KEY), BizErrorCode.FORBIDDEN);
        }
    }
}
