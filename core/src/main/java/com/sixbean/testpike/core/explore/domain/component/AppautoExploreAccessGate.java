package com.sixbean.testpike.core.explore.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.ExploreEnvelopeContract;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * Access gate for App (mobile) autonomous exploration: the master switch, a
 * declared target environment on the allow-list, and the app:// start-point
 * shape. Every refusal names the way back (key to open, field to correct,
 * where the environment list lives) through the keyed locale channel, so the
 * UI shows the sentence in the reader's language.
 */
@Component
public class AppautoExploreAccessGate {

    /** Master switch for App autonomous exploration (off unless opened). */
    public static final String KEY_APPAUTO_SWITCH = "ai.explore.appauto";

    /** Only development (1) and test (2) environments may be explored. */
    private static final Set<Integer> EXPLORABLE_ENV_TYPES = Set.of(1, 2);

    private final NamedParameterJdbcTemplate jdbc;
    private final SystemConfigReader configReader;
    private final ObjectMapper objectMapper;

    public AppautoExploreAccessGate(NamedParameterJdbcTemplate jdbc, SystemConfigReader configReader,
                                    ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.configReader = configReader;
        this.objectMapper = objectMapper;
    }

    /** Whether a start URL addresses an App package (app://) rather than a page. */
    public static boolean isAppStartUrl(String startUrl) {
        return ExploreEnvelopeContract.isAppStartUrl(startUrl);
    }

    /**
     * Refuse an App session unless the switch is open, the target environment
     * is declared, belongs to the project and is on the allow-list.
     */
    public void assertSessionAllowed(long projectId, String startUrl, Long envId) {
        if (!isAppStartUrl(startUrl)) {
            return;
        }
        assertSwitchOn();
        if (envId == null || envId <= 0) {
            throw new ServiceException(
                    "App exploration needs a declared target environment: only development/test "
                            + "environments on the allow-list can explore, and without the environment "
                            + "there is nothing to verify. Select the environment in the explore session form "
                            + "(the options come from the project environments).",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.exploreGate.envRequired");
        }
        if (startUrl.strip().substring(ExploreEnvelopeContract.APP_URL_PREFIX.length()).isBlank()) {
            throw new ServiceException(
                    "The App exploration start point is missing the package name to test: app:// must be "
                            + "followed by the package name, for example app://com.example.app. Change the start "
                            + "field in the explore session form to app:// plus the full package name "
                            + "(example: app://com.example.app), then start again.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.exploreGate.packageRequired");
        }
        Map<String, Object> env = jdbc.queryForList(
                        "SELECT id, project_id, env_type FROM tp_project_env WHERE id = :id",
                        new MapSqlParameterSource("id", envId))
                .stream().findFirst().orElse(null);
        if (env == null || ((Number) env.get("project_id")).longValue() != projectId) {
            throw new ServiceException(
                    "The App exploration target environment does not exist or does not belong to this "
                            + "project. Select an environment of this project again in the explore session form "
                            + "(project environments are maintained in the project management page).",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.exploreGate.envNotOwned");
        }
        int envType = ((Number) env.get("env_type")).intValue();
        if (envType == 4) {
            throw new ServiceException(
                    "App autonomous exploration is forbidden in a production environment (the environment "
                            + "allow-list is a hard rule). Switch to a development or test environment "
                            + "(project environment settings), then start again.",
                    BizErrorCode.FORBIDDEN)
                    .withMessageKey("appauto.exploreGate.productionForbidden");
        }
        if (!EXPLORABLE_ENV_TYPES.contains(envType)) {
            throw new ServiceException(
                    "This environment type (env_type=" + envType + ") is not on the explorable allow-list "
                            + "(development/test only). Switch to a test environment, or change it in the "
                            + "environment settings of the project management page to a development/test type "
                            + "and select it again.",
                    BizErrorCode.FORBIDDEN)
                    .withMessageKey("appauto.exploreGate.envTypeNotAllowed", envType);
        }
    }

    /** Refuse a mobile action envelope unless the master switch is open. */
    public void assertActAllowed(String actionJson) {
        if (!isMobileEnvelope(actionJson)) {
            return;
        }
        assertSwitchOn();
    }

    private void assertSwitchOn() {
        if (!configReader.getBoolean(KEY_APPAUTO_SWITCH, false)) {
            throw new ServiceException(DenialGuidanceFrame.switchClosedFeature("appauto.exploreApp",
                    KEY_APPAUTO_SWITCH), BizErrorCode.FORBIDDEN);
        }
    }

    private boolean isMobileEnvelope(String actionJson) {
        if (actionJson == null || actionJson.isBlank()) {
            return false;
        }
        try {
            JsonNode node = objectMapper.readTree(actionJson);
            return ExploreEnvelopeContract.isMobileEnvelope(
                    node.path("kind").asText(null), node.path("target").asText(null));
        } catch (Exception dirty) {
            return false;
        }
    }
}
