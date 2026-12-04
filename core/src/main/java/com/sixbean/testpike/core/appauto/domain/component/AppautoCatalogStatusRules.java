package com.sixbean.testpike.core.appauto.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Component;


@Component
public class AppautoCatalogStatusRules {

    
    public void requireValidStatus(int status) {
        if (status != 0 && status != 1) {
            throw new ServiceException("Status supports only 1=enabled / 0=disabled. Received \"" + status
                    + "\" - set the status to 1 (enabled) or 0 (disabled) and save again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.engine.err.statusUnsupported", status);
        }
    }
}
