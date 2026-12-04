package com.sixbean.testpike.core.perf.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the JMeter JMX renderer: an undeclared
 * pressure duration, a pressure model the template cannot render, an empty
 * step list, and the three step-target resolution failures (relative url
 * without a base address, unparsable target, target without scheme or host).
 *
 * <p>Every sentence names the offending value, quotes the on-screen entry that
 * repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the load-test surfaces.
 * Keep them in sync when the screens change.
 */
public final class PerfJmxRefusals {

    /** Workbench surface quoted by the duration and step repair paths. */
    private static final String WORKBENCH_ENTRY =
            "the scenario pressure settings in \"Perf Workbench\"";

    private PerfJmxRefusals() {
    }

    public static ServiceException durationMissing() {
        String message = "The load-test duration is not declared (pressure_config.durationSeconds"
                + " is missing or 0), so no runnable JMX artifact can be generated - fill in the"
                + " duration under " + WORKBENCH_ENTRY + " (example: durationSeconds=300)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.jmx.duration_missing");
    }

    public static ServiceException modelUnsupported(String model) {
        String shown = model == null || model.isBlank() ? "(blank)" : model;
        String message = "The JMeter engine cannot render the pressure model " + shown
                + " - supported models are CONSTANT_RPS/RAMP/SPIKE; switch that scenario to a"
                + " supported model or pick another engine under " + WORKBENCH_ENTRY
                + " (correct spelling: CONSTANT_RPS)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.jmx.model_unsupported", shown);
    }

    public static ServiceException stepsEmpty() {
        String message = "The scenario has no request steps (steps is empty), so no JMX artifact"
                + " can be generated - add at least one request step to the scenario under "
                + WORKBENCH_ENTRY + " (example: one GET step)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.jmx.steps_empty");
    }

    public static ServiceException baseAddressMissing(String stepUrl) {
        String message = "The step url is a relative path (" + stepUrl
                + ") but the load-test environment has no baseUrl - add the base address under"
                + " \"Environment configuration\" or write the step as a full URL"
                + " (example: https://api.example.com)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.jmx.base_address_missing", stepUrl);
    }

    public static ServiceException targetUnparsable(String candidate) {
        String message = "Cannot parse the step target address: " + candidate
                + " - check the concatenation of the environment baseUrl and the step url"
                + " (example: baseUrl=https://api.example.com, url=/v1/projects)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.jmx.target_unparsable", candidate);
    }

    public static ServiceException targetIncomplete(String candidate) {
        String message = "The step target address has no scheme or host: " + candidate
                + " - check the concatenation of the environment baseUrl and the step url"
                + " (example: baseUrl=https://api.example.com, url=/v1/projects)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.jmx.target_incomplete", candidate);
    }
}
