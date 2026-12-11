package com.sixbean.testpike.core.perf.api.dto;

import java.util.List;
import java.util.Map;

/**
 * Frozen payload of a drafted perf.scenario_save write (MCP tool-write channel). Only
 * the catalogued scenario knobs are carried (schedule fields and the CUSTOM script stay
 * page-only on purpose); the landing handler expands this into the canonical
 * {@link PerfScenarioInput} with nulls for the untouched extras, so an accepted draft
 * writes exactly what the digest promised.
 */
public record PerfScenarioDraftPayload(Long projectId, String name, Long envId,
                                       String pressureModel,
                                       Map<String, Integer> pressureConfig,
                                       String loginStrategy,
                                       List<Map<String, Object>> steps,
                                       Map<String, Double> slaJson, String isolationMode,
                                       Long datasetId, String engine, Long operatorId) {
}
