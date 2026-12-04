package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.core.appauto.api.dto.AppautoEngineAvailabilityInfo;
import com.sixbean.testpike.core.appauto.api.dto.AppautoEngineInfo;
import com.sixbean.testpike.core.appauto.domain.service.AppautoAvailabilityService;
import com.sixbean.testpike.core.appauto.domain.service.AppautoEngineService;
import com.sixbean.testpike.core.executor.domain.component.AppAutoDispatchSupport;
import com.sixbean.testpike.core.executor.domain.service.ExecutorService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Engine availability reconciliation: catalog face (engine rows + shelf
 * status) against the capability face reported by online executors. Missing
 * reasons are honest views, never errors; every display sentence comes from
 * the bundle so the panel keeps its wording while locale switching travels
 * through the client channel.
 */
@Service
public class AppautoAvailabilityServiceImpl implements AppautoAvailabilityService {

    /** Display wording of the missing reasons (one bundle, no sentences in code). */
    private static final String BUNDLE = "locales.appauto-availability";

    private static final String CAPABILITY_ENGINES_KEY = "engines";

    private final AppautoEngineService engineService;
    private final ExecutorService executorService;
    private final AppAutoDispatchSupport dispatchSupport;

    public AppautoAvailabilityServiceImpl(AppautoEngineService engineService,
                                          ExecutorService executorService,
                                          AppAutoDispatchSupport dispatchSupport) {
        this.engineService = engineService;
        this.executorService = executorService;
        this.dispatchSupport = dispatchSupport;
    }

    @Override
    public List<AppautoEngineAvailabilityInfo> availability(boolean includeDisabled) {
        List<AppautoEngineInfo> engines = engineService.listEngines(includeDisabled);
        List<Map<String, Object>> onlineCaps = executorService.onlineCapabilities();
        int onlineCount = onlineCaps.size();
        List<AppautoEngineAvailabilityInfo> rows = new ArrayList<>(engines.size());
        for (AppautoEngineInfo engine : engines) {
            rows.add(reconcile(engine, onlineCaps, onlineCount));
        }
        return rows;
    }

    private AppautoEngineAvailabilityInfo reconcile(AppautoEngineInfo engine,
                                                    List<Map<String, Object>> onlineCaps,
                                                    int onlineCount) {
        if (engine.status() != 1) {
            return new AppautoEngineAvailabilityInfo(engine.code(), false, 0, List.of(
                    LocaleBundleText.text(BUNDLE, "disabled.reason", engine.name()),
                    healthFaceNote()));
        }
        long reported = onlineCaps.stream()
                .filter(caps -> dispatchSupport.covers(caps, CAPABILITY_ENGINES_KEY, engine.code()))
                .count();
        if (reported > 0) {
            return new AppautoEngineAvailabilityInfo(engine.code(), true, (int) reported, List.of());
        }
        List<String> reasons = new ArrayList<>(2);
        if (onlineCount == 0) {
            reasons.add(LocaleBundleText.text(BUNDLE, "noOnline.reason"));
        } else {
            reasons.add(LocaleBundleText.text(BUNDLE, "notReported.reason",
                    String.valueOf(onlineCount), engine.name()));
        }
        reasons.add(healthFaceNote());
        return new AppautoEngineAvailabilityInfo(engine.code(), false, 0, List.copyOf(reasons));
    }

    private String healthFaceNote() {
        return LocaleBundleText.text(BUNDLE, "healthFace.note");
    }
}
