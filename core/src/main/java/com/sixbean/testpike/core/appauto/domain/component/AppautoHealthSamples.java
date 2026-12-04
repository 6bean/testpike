package com.sixbean.testpike.core.appauto.domain.component;

import com.sixbean.testpike.common.defect.DefectLabels;
import com.sixbean.testpike.common.util.LocaleBundleText;

import java.util.LinkedHashMap;
import java.util.Map;


public class AppautoHealthSamples {

    
    private static final int STATUS_SUCCESS = 3;

 
    private static final int AI_UNCLASSIFIED = 0;

    private static final String BUNDLE = "locales.appauto-health";

    private int total;
    private int pass;
    private final Map<String, Integer> errorDist = new LinkedHashMap<>();
    private final Map<String, Integer> aiDist = new LinkedHashMap<>();

    
    public void accept(int status, Integer errorType, Integer aiClass) {
        total++;
        if (status == STATUS_SUCCESS) {
            pass++;
            return;
        }
        errorDist.merge(DefectLabels.errorTypeLabel(
                errorType == null ? AI_UNCLASSIFIED : errorType), 1, Integer::sum);
        aiDist.merge(aiFailureLabel(aiClass), 1, Integer::sum);
    }

    
    public int total() {
        return total;
    }

    
    public int passCount() {
        return pass;
    }

    
    public Map<String, Integer> errorDist() {
        return errorDist;
    }

 
    public Map<String, Integer> aiDist() {
        return aiDist;
    }

    private static String aiFailureLabel(Integer aiClass) {
        if (aiClass == null) {
            return LocaleBundleText.text(BUNDLE, "label.unclassified");
        }
        return switch (aiClass) {
            case 1 -> LocaleBundleText.text(BUNDLE, "label.productDefect");
            case 2 -> LocaleBundleText.text(BUNDLE, "label.aiLocateError");
            case 3 -> LocaleBundleText.text(BUNDLE, "label.envIssue");
            default -> LocaleBundleText.text(BUNDLE, "label.unclassified");
        };
    }
}
