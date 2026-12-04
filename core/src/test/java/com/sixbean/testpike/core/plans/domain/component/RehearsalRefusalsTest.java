package com.sixbean.testpike.core.plans.domain.component;

import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;

/**
 * Key-anchor contract for the rehearsal gate refusals: every sentence the gate
 * can refuse with carries a stable dictionary key plus the offending values as
 * positional parameters, while the English sentence stays as the fallback and
 * still names those values.
 */
class RehearsalRefusalsTest {

    @Test
    void masterSwitchOffCarriesTheKey() {
        assertKey(RehearsalRefusals.masterSwitchOff("ai.chat.exec-enabled"),
                "plans.rehearsal.master_switch_off", "ai.chat.exec-enabled");
    }

    @Test
    void subSwitchOffCarriesTheKey() {
        assertKey(RehearsalRefusals.subSwitchOff("ai.chat.rehearsal-run.enabled"),
                "plans.rehearsal.sub_switch_off", "ai.chat.rehearsal-run.enabled");
    }

    @Test
    void whitelistEmptyCarriesTheKey() {
        assertKey(RehearsalRefusals.whitelistEmpty("ai.chat.exec-project-whitelist"),
                "plans.rehearsal.whitelist_empty", "ai.chat.exec-project-whitelist");
    }

    @Test
    void projectNotListedCarriesProjectAndKey() {
        assertKey(RehearsalRefusals.projectNotListed(42L, "ai.chat.exec-project-whitelist"),
                "plans.rehearsal.project_not_listed", "42",
                "ai.chat.exec-project-whitelist");
    }

    @Test
    void batchIdMissingCarriesTheKey() {
        assertKey(RehearsalRefusals.batchIdMissing(), "plans.rehearsal.batch_id_missing");
    }

    @Test
    void batchNotFoundCarriesTheKeyAndBatchId() {
        assertKey(RehearsalRefusals.batchNotFound(512L), "plans.rehearsal.batch_not_found", "512");
    }

    @Test
    void batchOutOfProjectCarriesTheKeyAndBatchId() {
        assertKey(RehearsalRefusals.batchOutOfProject(512L),
                "plans.rehearsal.batch_out_of_project", "512");
    }
}
