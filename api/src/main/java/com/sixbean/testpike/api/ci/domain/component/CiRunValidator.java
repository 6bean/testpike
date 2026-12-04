package com.sixbean.testpike.api.ci.domain.component;

import com.sixbean.testpike.api.ci.api.dto.CiRunInput;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Component;

import java.util.Set;


@Component
public class CiRunValidator {

    
    static final Set<String> OVERRIDE_KEYS = Set.of("url", "accountRef");

    
    public void validate(CiRunInput input) {
        if (input == null) {
            throw new ServiceException("Request body is required: provide either batch (draft batch id) "
                    + "or profile (batch template name, paired with projectId)", BizErrorCode.VALIDATION_ERROR);
        }
        boolean hasBatch = input.batch() != null;
        boolean hasProfile = input.profile() != null && !input.profile().isBlank();
        if (!hasBatch && !hasProfile) {
            throw new ServiceException("Provide exactly one of batch or profile: batch triggers an "
                    + "existing draft batch id, profile creates a run from a template name (requires projectId)",
                    BizErrorCode.VALIDATION_ERROR);
        }
        if (hasBatch && hasProfile) {
            throw new ServiceException("batch and profile cannot both be set: use batch to trigger an "
                    + "existing batch directly, or profile to create a new batch from a template",
                    BizErrorCode.VALIDATION_ERROR);
        }
        if (hasProfile && input.projectId() == null) {
            throw new ServiceException("The profile path requires projectId (templates resolve per project)",
                    BizErrorCode.VALIDATION_ERROR);
        }
        if (input.envOverrides() != null) {
            for (String key : input.envOverrides().keySet()) {
                if (!OVERRIDE_KEYS.contains(key)) {
                    throw new ServiceException("envOverrides contains an unsupported key \"" + key
                            + "\": only url (overrides the execution base) and accountRef (credential reference) are valid",
                            BizErrorCode.VALIDATION_ERROR);
                }
            }
        }
    }
}
