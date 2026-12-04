package com.sixbean.testpike.admin.ai.infrastructure.remote.client;

import com.sixbean.testpike.admin.testsupport.RepoSourceReader;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shape contract for the batch defaults door (GET /ai/batch/limit). One door,
 * two halves: the row cap and the default-enumeration switch. The page must
 * never have to guess when the switch half is absent, so the normalization
 * fallback (on) is pinned at every layer the value rides through — core read,
 * internal door echo, admin bridge passthrough, and the seed migration.
 * Static source assertions follow the bridge-contract precedent in this package
 * (reflection/read of the source of truth, no second implementation).
 */
class RestCoreAiBatchClientLimitContractTest {

    private static final String KEY = "ai.gen.batch.auto-enumerate.enabled";

    private static String read(String rel) throws Exception {
        return RepoSourceReader.read(rel);
    }

    @Test
    void coreReadsTheKeyWithAnOnFallbackAndTheDoorEchoesBothHalves() throws Exception {
        String impl = read("core/src/main/java/com/sixbean/testpike/core/ai/domain/service/impl/AiBatchServiceImpl.java");
        assertThat(impl).contains("KEY_BATCH_AUTO_ENUMERATE = \"" + KEY + "\"");
        assertThat(impl).containsPattern("(?s)currentAutoEnumerate\\(\\)[\\s\\S]*getBoolean\\(\\s*KEY_BATCH_AUTO_ENUMERATE\\s*,\\s*true");
        String door = read("core/src/main/java/com/sixbean/testpike/core/ai/api/controller/AiBatchInternalController.java");
        assertThat(door).contains("\"autoEnumerate\"");
        assertThat(door).contains("currentAutoEnumerate()");
    }

    @Test
    void adminBridgeNormalizesTheSwitchHalfToOnWhenTheCoreIsOlder() throws Exception {
        String client = read("admin/src/main/java/com/sixbean/testpike/admin/ai/infrastructure/remote/client/RestCoreAiBatchClient.java");
        assertThat(client).containsPattern("(?s)autoEnumerate[\\s\\S]*\\? 1 : body.get\\(\"autoEnumerate\"\\)");
        // The controller passes the whole map through — no second default table.
        String controller = read("admin/src/main/java/com/sixbean/testpike/admin/ai/api/controller/AiController.java");
        assertThat(controller).contains("coreAiBatchClient.batchLimit()");
    }

    @Test
    void seedMigrationCarriesTheSameKeyWithTheOnValue() throws Exception {
        String seed = read("db/migration/V613__gen_batch_auto_enumerate_seed.sql");
        assertThat(seed).contains("'" + KEY + "', 'true'");
        assertThat(seed).contains("ON CONFLICT (config_key) DO NOTHING");
    }

    @Test
    void concurrencyWidthRidesTheSameDoorWithTheShippedThree() throws Exception {
        String impl = read("core/src/main/java/com/sixbean/testpike/core/ai/domain/service/impl/AiBatchServiceImpl.java");
        assertThat(impl).contains("KEY_SCENARIO_PREVIEW_CONCURRENCY = \"ai.gen.scenario-preview.concurrency\"");
        assertThat(impl).contains("DEFAULT_SCENARIO_CONCURRENCY = 3");
        assertThat(impl).containsPattern("(?s)currentScenarioConcurrency\\(\\)[\\s\\S]*getInt\\(\\s*KEY_SCENARIO_PREVIEW_CONCURRENCY\\s*,\\s*DEFAULT_SCENARIO_CONCURRENCY");
        String door = read("core/src/main/java/com/sixbean/testpike/core/ai/api/controller/AiBatchInternalController.java");
        assertThat(door).contains("\"scenarioConcurrency\"");
        assertThat(door).contains("currentScenarioConcurrency()");
        // The admin bridge keeps an older core from silently dropping the width;
        // the fallback literal must equal the shipped default (single table).
        String client = read("admin/src/main/java/com/sixbean/testpike/admin/ai/infrastructure/remote/client/RestCoreAiBatchClient.java");
        assertThat(client).containsPattern("(?s)scenarioConcurrency[\\s\\S]*\\? 3 : body.get\\(\"scenarioConcurrency\"\\)");
        String seed = read("db/migration/V679__ai_gen_scenario_preview_concurrency_seed.sql");
        assertThat(seed).contains("'ai.gen.scenario-preview.concurrency', '3'");
        assertThat(seed).contains("ON CONFLICT (config_key) DO NOTHING");
    }

    @Test
    void adaptiveCeilingRidesTheSameDoor() throws Exception {
        String impl = read("core/src/main/java/com/sixbean/testpike/core/ai/domain/service/impl/AiBatchServiceImpl.java");
        assertThat(impl).contains("KEY_SCENARIO_PREVIEW_CONCURRENCY_MAX = \"ai.gen.scenario-preview.concurrency-max\"");
        assertThat(impl).contains("DEFAULT_SCENARIO_CONCURRENCY_MAX = 8");
        assertThat(impl).contains("SCENARIO_CONCURRENCY_MAX_UPPER = 16");
        // The effective ceiling never drops below the base width.
        assertThat(impl).containsPattern(
                "(?s)currentScenarioConcurrencyMax\\(\\)[\\s\\S]*Math\\.max\\(currentScenarioConcurrency\\(\\), bounded\\)");
        String door = read("core/src/main/java/com/sixbean/testpike/core/ai/api/controller/AiBatchInternalController.java");
        assertThat(door).contains("\"scenarioConcurrencyMax\"");
        assertThat(door).contains("currentScenarioConcurrencyMax()");
        String client = read("admin/src/main/java/com/sixbean/testpike/admin/ai/infrastructure/remote/client/RestCoreAiBatchClient.java");
        assertThat(client).containsPattern(
                "(?s)scenarioConcurrencyMax[\\s\\S]*\\? 8 : body\\.get\\(\"scenarioConcurrencyMax\"\\)");
        String config = read("core/src/main/java/com/sixbean/testpike/core/config/domain/service/impl/ConfigServiceImpl.java");
        assertThat(config).containsPattern(
                "(?s)ai\\.gen\\.scenario-preview\\.concurrency-max[\\s\\S]*requireIntInRange\\(key, input\\.configValue\\(\\), 1, 16\\)");
        String seed = read("db/migration/V778__scenario_preview_concurrency_max_seed.sql");
        assertThat(seed).contains("'ai.gen.scenario-preview.concurrency-max', '8'");
        assertThat(seed).contains("ON CONFLICT (config_key) DO NOTHING");
    }
}
