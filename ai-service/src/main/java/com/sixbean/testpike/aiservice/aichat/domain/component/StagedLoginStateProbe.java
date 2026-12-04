package com.sixbean.testpike.aiservice.aichat.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Core-backed probe of one screenshot staging slot: names plus row kinds, used
 * by the login-state draft emitter to align every card row onto the server's
 * spelling and to label what each tick authorises.
 * <p>Fail-soft by design: a door exception answers the empty list, and the
 * emitter then refuses its card honestly instead of offering rows the landing
 * door would refuse forever.
 */
public class StagedLoginStateProbe implements LoginStateStagedNames {

    private static final Logger log = LoggerFactory.getLogger(StagedLoginStateProbe.class);

    private final CoreGateway coreGateway;

    public StagedLoginStateProbe(CoreGateway coreGateway) {
        this.coreGateway = coreGateway;
    }

    @Override
    public List<String> names(String stagingToken) {
        return rows(stagingToken).stream().map(StagedLoginRow::name).toList();
    }

    @Override
    public List<StagedLoginRow> rows(String stagingToken) {
        try {
            return coreGateway.getStagedLoginStateRows(stagingToken);
        } catch (RuntimeException probeDown) {
            log.warn("Staged login row probe failed, draft proposal omitted this turn reason={}",
                    probeDown.getMessage());
            return List.of();
        }
    }
}
