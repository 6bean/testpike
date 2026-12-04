package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.UiActionContract;
import com.sixbean.testpike.core.appauto.api.dto.AppautoEngineInfo;
import com.sixbean.testpike.core.appauto.api.dto.AppautoEnvProfileInfo;
import com.sixbean.testpike.core.appauto.api.dto.AppautoPortabilityInfo;
import com.sixbean.testpike.core.appauto.domain.service.AppautoEngineService;
import com.sixbean.testpike.core.appauto.domain.service.AppautoEnvProfileService;
import com.sixbean.testpike.core.appauto.domain.service.AppautoPortabilityService;
import com.sixbean.testpike.core.executor.domain.component.AppAutoDispatchSupport;
import com.sixbean.testpike.core.script.api.dto.ScriptInfo;
import com.sixbean.testpike.core.script.domain.service.ScriptService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;


@Service
public class AppautoPortabilityServiceImpl implements AppautoPortabilityService {

    /** Wording bundle of the portability precheck result lines; no display sentence is composed here. */
    private static final String BUNDLE = "locales.appauto-portability";

    private static final Map<String, String> FRAMEWORK_FLAG_KEYS = Map.of("FLUTTER", "flutter");

    private final JdbcTemplate jdbcTemplate;
    private final ScriptService scriptService;
    private final AppAutoDispatchSupport dispatchSupport;
    private final AppautoEngineService engineService;
    private final AppautoEnvProfileService envProfileService;

    public AppautoPortabilityServiceImpl(JdbcTemplate jdbcTemplate,
                                         ScriptService scriptService,
                                         AppAutoDispatchSupport dispatchSupport,
                                         AppautoEngineService engineService,
                                         AppautoEnvProfileService envProfileService) {
        this.jdbcTemplate = jdbcTemplate;
        this.scriptService = scriptService;
        this.dispatchSupport = dispatchSupport;
        this.engineService = engineService;
        this.envProfileService = envProfileService;
    }

    @Override
    public AppautoPortabilityInfo precheck(long projectId, long caseId, String engineCode) {
        Map<String, Object> caseRow = jdbcTemplate.query(
                "SELECT project_id, title, automation_target, appauto_engine, appauto_env_profile_id"
                        + " FROM tp_test_case WHERE id = ? AND deleted = 0",
                rs -> rs.next() ? Map.of(
                        "projectId", rs.getLong("project_id"),
                        "title", String.valueOf(rs.getString("title")),
                        "automationTarget", String.valueOf(rs.getString("automation_target")),
                        "engine", String.valueOf(rs.getString("appauto_engine")),
                        "profileId", rs.getObject("appauto_env_profile_id") == null
                                ? "" : String.valueOf(rs.getLong("appauto_env_profile_id")))
                        : null,
                caseId);
        if (caseRow == null) {
            throw new ServiceException("Case " + caseId + " does not exist or has been deleted - the"
                    + " portability precheck needs the current version of the case, so check it in the"
                    + " \"Case management\" list and start again", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.rerun.err.caseNotFound", String.valueOf(caseId));
        }
        if (!Long.valueOf(projectId).equals(caseRow.get("projectId"))) {
            throw new ServiceException("This case belongs to another project, so the precheck cannot"
                    + " start here - switch to the owning project in the header project picker (member"
                    + " setup lives on the \"Project management\" page) and retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.rerun.err.foreignProject");
        }
        if (engineCode == null || engineCode.isBlank()) {
            throw new ServiceException("The portability precheck needs a target engine (the engine to"
                    + " run on) - pick one in the engine selection card of the \"Case details\" page"
                    + " and retry", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.rerun.err.engineRequired");
        }
        AppautoEngineInfo target = engineService.getByCode(
                engineCode.trim().toUpperCase(Locale.ROOT));
        if (target.status() != 1) {
            throw new ServiceException("Target engine \"" + target.name() + " (" + target.code()
                    + ")\" is disabled or de-listed, so the precheck would not pretend it can run -"
                    + " enable it in the engine center page or choose another engine",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.rerun.err.engineDisabled",
                            target.name(), target.code());
        }
        ScriptInfo script = scriptService.getByCaseId(caseId);
        List<Map<String, Object>> steps = dispatchSupport.extractAppSteps(
                script == null ? null : script.actionJson());
        String verbExamples = String.join("/", UiActionContract.IR_VERBS.stream()
                .map(v -> "app." + v).toList());
        if (steps.isEmpty()) {
            throw new ServiceException("This case has no app.* IR steps (or mixes web steps in), so"
                    + " the portability precheck only applies to pure App cases - add the actions in"
                    + " the App step section of the case first (format: every action starts with app.,"
                    + " e.g. " + verbExamples + ")", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.rerun.err.appStepsRequired", verbExamples);
        }

        List<String> rewrites = collectVerbAndFrameworkGaps(target, steps,
                caseRow.get("profileId").toString());
        rewrites.addAll(collectWebviewLandingGaps(target, steps));
        List<String> degradations = List.of();
        String sourceEngine = caseRow.get("engine").toString();
        if (!sourceEngine.isBlank() && !"null".equals(sourceEngine)) {
            degradations = collectFlagShrink(sourceEngine, target);
        }
        String verdict = !rewrites.isEmpty() ? AppautoPortabilityInfo.REWRITE
                : !degradations.isEmpty() ? AppautoPortabilityInfo.DEGRADED
                        : AppautoPortabilityInfo.RUNNABLE;
        List<String> items = new ArrayList<>(rewrites.size() + degradations.size());
        items.addAll(rewrites);
        items.addAll(degradations);
        return new AppautoPortabilityInfo(target.code(), target.name(), caseId,
                caseRow.get("title").toString(), verdict, List.copyOf(items), steps.size());
    }

 
    private List<String> collectVerbAndFrameworkGaps(AppautoEngineInfo target,
                                                     List<Map<String, Object>> steps,
                                                     String profileIdRef) {
        List<String> gaps = new ArrayList<>();
        Map<String, Boolean> caps = target.capabilities() == null ? Map.of() : target.capabilities();
        for (Map<String, Object> step : steps) {
            String action = String.valueOf(step.get("action"));
            if (!UiActionContract.isAppAction(action)) {
                continue;
            }
            String verb = action.substring(UiActionContract.APP_NAMESPACE.length());
            if (!Boolean.TRUE.equals(caps.get(verb))) {
                gaps.add(text("gap.verb", step.getOrDefault("stepNo", "?"), action,
                        target.name()));
            }
        }
        for (String note : collectFrameworkGaps(profileIdRef, target)) {
            gaps.add(note);
        }
        return gaps;
    }

    
    private List<String> collectWebviewLandingGaps(AppautoEngineInfo target,
                                                   List<Map<String, Object>> steps) {
        boolean targetCapable = target.capabilities() != null
                && Boolean.TRUE.equals(target.capabilities().get("webview-hybrid"));
        if (targetCapable) {
            return List.of();
        }
        List<String> gaps = new ArrayList<>();
        for (Map<String, Object> step : steps) {
            if (!UiActionContract.stepRequestsWebview(step)) {
                continue;
            }
            gaps.add(text("gap.webview", step.getOrDefault("stepNo", "?"), step.get("action"),
                    target.name()));
        }
        return gaps;
    }

    
    private List<String> collectFrameworkGaps(String profileIdRef, AppautoEngineInfo target) {
        if (profileIdRef == null || profileIdRef.isBlank()) {
            return List.of();
        }
        AppautoEnvProfileInfo profile = envProfileService.get(Long.parseLong(profileIdRef));
        Object framework = profile.payload() == null ? null : profile.payload().get("appFramework");
        String fw = framework == null ? "" : String.valueOf(framework).trim().toUpperCase(Locale.ROOT);
        String flagKey = FRAMEWORK_FLAG_KEYS.get(fw);
        if (flagKey == null) {
            return List.of();
        }
        boolean supported = target.capabilities() != null
                && Boolean.TRUE.equals(target.capabilities().get(flagKey));
        if (supported) {
            return List.of();
        }
        return List.of(text("gap.framework", fw, profile.name(), target.name(), flagKey));
    }

    
    private List<String> collectFlagShrink(String sourceEngineCode, AppautoEngineInfo target) {
        AppautoEngineInfo source;
        try {
            source = engineService.getByCode(sourceEngineCode.toUpperCase(Locale.ROOT));
        } catch (ServiceException e) {
            return List.of();
        }
        if (source.capabilities() == null) {
            return List.of();
        }
        Set<String> notes = new LinkedHashSet<>();
        for (String flag : UiActionContract.CAPABILITY_FLAGS) {
            boolean src = Boolean.TRUE.equals(source.capabilities().get(flag));
            boolean dst = target.capabilities() != null
                    && Boolean.TRUE.equals(target.capabilities().get(flag));
            if (src && !dst) {
                notes.add(text("note.flagShrink", source.name(), flag, target.name()));
            }
        }
        return List.copyOf(notes);
    }

    /** Reads one display pattern from the wording bundle; args are pre-stringified to keep digits literal. */
    private static String text(String key, Object... args) {
        String pattern = ResourceBundle.getBundle(BUNDLE).getString(key);
        if (args.length == 0) {
            return pattern;
        }
        String[] values = new String[args.length];
        for (int i = 0; i < args.length; i++) {
            values[i] = String.valueOf(args[i]);
        }
        return new MessageFormat(pattern).format(values);
    }
}
