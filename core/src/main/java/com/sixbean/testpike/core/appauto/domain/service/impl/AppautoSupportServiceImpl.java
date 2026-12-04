package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.sixbean.testpike.core.appauto.api.dto.AppautoEngineInfo;
import com.sixbean.testpike.core.appauto.api.dto.AppautoHealthGroupView;
import com.sixbean.testpike.core.appauto.api.dto.AppautoSupportView;
import com.sixbean.testpike.core.appauto.domain.component.AppautoConfigReader;
import com.sixbean.testpike.core.appauto.domain.component.AppautoHealthSamples;
import com.sixbean.testpike.core.appauto.domain.service.AppautoEngineService;
import com.sixbean.testpike.core.appauto.domain.service.AppautoSupportService;
import com.sixbean.testpike.core.cluster.api.dto.ClusterComponentInfo;
import com.sixbean.testpike.core.cluster.api.dto.ComponentVerdict;
import com.sixbean.testpike.core.cluster.domain.component.ComponentSupportRules;
import com.sixbean.testpike.core.cluster.domain.service.ClusterComponentService;
import com.sixbean.testpike.core.executor.domain.component.AppAutoDispatchSupport;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.TreeMap;


@Service
public class AppautoSupportServiceImpl implements AppautoSupportService {

    /** Wording bundle of the support matrix lines; no display sentence is composed here. */
    private static final String BUNDLE = "locales.appauto-support";

    private static final double RATE_SCALE = 10000.0;

    private static final List<String> STRICT_FIRST = List.of(
            ComponentVerdict.RED, ComponentVerdict.UNKNOWN,
            ComponentVerdict.YELLOW, ComponentVerdict.GREEN);

    private static final String UNKNOWN_ENGINE_NAME_KEY = "engine.unknown";

    private static final String UNKNOWN_KEY = "";

    private final AppautoEngineService engineService;
    private final AppAutoDispatchSupport appAutoDispatchSupport;
    private final ClusterComponentService componentService;
    private final AppautoConfigReader appautoConfigReader;
    private final JdbcTemplate jdbcTemplate;

    public AppautoSupportServiceImpl(AppautoEngineService engineService,
                                     AppAutoDispatchSupport appAutoDispatchSupport,
                                     ClusterComponentService componentService,
                                     AppautoConfigReader appautoConfigReader,
                                     JdbcTemplate jdbcTemplate) {
        this.engineService = engineService;
        this.appAutoDispatchSupport = appAutoDispatchSupport;
        this.componentService = componentService;
        this.appautoConfigReader = appautoConfigReader;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<AppautoSupportView> support(long projectId) {
        int windowDays = appautoConfigReader.supportWindowDays();
        double minRate = appautoConfigReader.supportPassRateMin() / 100.0;
        Map<String, Map<String, AppautoHealthSamples>> healthByEngine =
                aggregateHealth(projectId, windowDays);
        List<ClusterComponentInfo> ledger = componentService.listAll();

        List<AppautoSupportView> out = new ArrayList<>();
        Set<String> emitted = new LinkedHashSet<>();
        for (AppautoEngineInfo engine : engineService.listEngines(true)) {
            String key = engine.code().toUpperCase(Locale.ROOT);
            out.add(viewFor(engine.code(), engine.name(), engine.status() == 1,
                    versionDim(engine, ledger),
                    healthByEngine.getOrDefault(key, Map.of()), windowDays, minRate));
            emitted.add(key);
        }
        for (Map.Entry<String, Map<String, AppautoHealthSamples>> entry : healthByEngine.entrySet()) {
            if (UNKNOWN_KEY.equals(entry.getKey()) || emitted.contains(entry.getKey())) {
                continue;
            }
            out.add(viewFor(entry.getKey(), entry.getKey(), false,
                    gray(text("version.reason.unknownEngine", entry.getKey())),
                    entry.getValue(), windowDays, minRate));
        }
        if (healthByEngine.containsKey(UNKNOWN_KEY)) {
            out.add(viewFor(null, text(UNKNOWN_ENGINE_NAME_KEY), false,
                    gray(text("version.reason.unknownGroup")),
                    healthByEngine.get(UNKNOWN_KEY), windowDays, minRate));
        }
        return out;
    }


    private Map<String, Map<String, AppautoHealthSamples>> aggregateHealth(long projectId,
                                                                           int windowDays) {
        Map<String, Map<String, AppautoHealthSamples>> byEngine = new LinkedHashMap<>();
        for (Map<String, Object> row : terminalRows(projectId, windowDays)) {
            String actionJson = (String) row.get("action_json");
            String engineCode = appAutoDispatchSupport.envelopeEngineCode(actionJson);
            String engineKey = engineCode == null || engineCode.isBlank()
                    ? UNKNOWN_KEY : engineCode.trim().toUpperCase(Locale.ROOT);
            String platform = appAutoDispatchSupport.envelopePlatformCode(actionJson);
            String platformKey = platform == null ? UNKNOWN_KEY : platform;
            byEngine.computeIfAbsent(engineKey, k -> new LinkedHashMap<>())
                    .computeIfAbsent(platformKey, k -> new AppautoHealthSamples())
                    .accept(((Number) row.get("status")).intValue(),
                            (Integer) row.get("error_type"),
                            (Integer) row.get("ai_failure_class"));
        }
        return byEngine;
    }

    private List<Map<String, Object>> terminalRows(long projectId, int windowDays) {
        return jdbcTemplate.queryForList("""
                SELECT status, error_type, ai_failure_class, action_json FROM tp_exec_task
                WHERE task_type = 6 AND status IN (3, 4, 5) AND project_id = ?
                  AND COALESCE(finished_at, started_at, created_at)
                      >= CURRENT_TIMESTAMP - (? || ' days')::interval
                """, projectId, String.valueOf(windowDays));
    }


    private ComponentVerdict versionDim(AppautoEngineInfo engine, List<ClusterComponentInfo> ledger) {
        Set<String> families = ComponentSupportRules.familiesForRuntimeReq(engine.runtimeVersionReq());
        if (families.isEmpty()) {
            return gray(text("version.reason.missingRequirement", engine.code()));
        }
        ComponentVerdict strictest = null;
        for (ClusterComponentInfo row : ledger) {
            if (!families.contains(row.componentFamily())) {
                continue;
            }
            ComponentVerdict verdict = ComponentSupportRules.judge(row.componentFamily(),
                    row.currentVersion(), row.requirement(), row.targetVersion());
            strictest = tighter(strictest, verdict, row, engine);
        }
        if (strictest == null) {
            return gray(text("version.reason.noLedger", String.join("/", families)));
        }
        return strictest;
    }

    private ComponentVerdict tighter(ComponentVerdict current, ComponentVerdict candidate,
                                     ClusterComponentInfo row, AppautoEngineInfo engine) {
        if (current == null) {
            return new ComponentVerdict(candidate.supportState(),
                    text("version.reason.node", row.nodeId(), row.componentFamily(),
                            candidate.stateReason()));
        }
        boolean worse = STRICT_FIRST.indexOf(candidate.supportState())
                < STRICT_FIRST.indexOf(current.supportState());
        if (!worse) {
            return current;
        }
        return new ComponentVerdict(candidate.supportState(),
                text("version.reason.nodeStrictest", row.nodeId(), row.componentFamily(),
                        engine.code(), candidate.stateReason()));
    }


    private AppautoSupportView viewFor(String code, String name, boolean enabled,
                                       ComponentVerdict version,
                                       Map<String, AppautoHealthSamples> platforms,
                                       int windowDays, double minRate) {
        List<AppautoHealthGroupView> groups = new ArrayList<>(platforms.size());
        int samples = 0;
        int passes = 0;
        for (Map.Entry<String, AppautoHealthSamples> entry : new TreeMap<>(platforms).entrySet()) {
            AppautoHealthSamples gs = entry.getValue();
            samples += gs.total();
            passes += gs.passCount();
            groups.add(new AppautoHealthGroupView(
                    UNKNOWN_KEY.equals(entry.getKey()) ? null : entry.getKey(),
                    gs.total(), gs.passCount(), rate(gs.passCount(), gs.total()),
                    Map.copyOf(gs.errorDist()), Map.copyOf(gs.aiDist())));
        }
        double rate = rate(passes, samples);
        String healthState;
        if (samples == 0) {
            healthState = ComponentVerdict.UNKNOWN;
        } else if (rate < minRate) {
            healthState = ComponentVerdict.YELLOW;
        } else {
            healthState = ComponentVerdict.GREEN;
        }
        return new AppautoSupportView(code, name, enabled,
                version.supportState(), version.stateReason(),
                healthState, samples, rate, List.copyOf(groups),
                conclude(name, version.supportState(), healthState, samples, rate, windowDays),
                caliber(windowDays));
    }

    private String conclude(String name, String versionState, String healthState,
                            int samples, double rate, int windowDays) {
        int pct = (int) Math.round(rate * 100);
        String head = text("conclusion.head", name, stateWord(versionState));
        if (samples == 0) {
            return text("conclusion.noSamples", head, String.valueOf(windowDays));
        }
        if (ComponentVerdict.YELLOW.equals(healthState)) {
            return text("conclusion.belowLine", head, String.valueOf(windowDays),
                    String.valueOf(pct));
        }
        return text("conclusion.healthy", head, String.valueOf(windowDays), String.valueOf(pct));
    }

    private String stateWord(String state) {
        return switch (state) {
            case ComponentVerdict.GREEN -> text("state.green");
            case ComponentVerdict.YELLOW -> text("state.yellow");
            case ComponentVerdict.RED -> text("state.red");
            default -> text("state.unknown");
        };
    }

    private String caliber(int windowDays) {
        return text("caliber.note", String.valueOf(windowDays));
    }

    private static String text(String key, Object... args) {
        String pattern = ResourceBundle.getBundle(BUNDLE).getString(key);
        return args.length == 0 ? pattern : new MessageFormat(pattern).format(args);
    }

    private static ComponentVerdict gray(String reason) {
        return new ComponentVerdict(ComponentVerdict.UNKNOWN, reason);
    }

    private static double rate(int pass, int total) {
        return total == 0 ? 0 : Math.round((double) pass / total * RATE_SCALE) / RATE_SCALE;
    }
}
