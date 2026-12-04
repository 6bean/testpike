package com.sixbean.testpike.core.requirement.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.requirement.api.dto.RequirementBatchDeleteFailure;
import com.sixbean.testpike.core.requirement.api.dto.RequirementBatchDeleteResult;
import com.sixbean.testpike.core.requirement.api.dto.RequirementInfo;
import com.sixbean.testpike.core.requirement.domain.service.RequirementService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Batch delete for requirement points. There is no second delete path here: the
 * component only decides the order and the per-item scope, then delegates each
 * row to {@link RequirementService#delete} - the same soft-delete,
 * version-bump and audit-snapshot path the single-row door uses. Because the
 * delegation goes through the service proxy, every item commits on its own and
 * one refused item never rolls back the ones already deleted.
 *
 * <p>Selection ceiling rides the hot key {@value #MAX_IDS_KEY} (default 200);
 * an over-limit or empty selection is refused before the first write so the
 * caller never sees a half-applied batch caused by a bad request.
 */
@Component
public class RequirementBatchDeletion {

    /** Hot-update key: items one batch delete may carry (default {@value #MAX_IDS_FALLBACK}). */
    public static final String MAX_IDS_KEY = "requirement.batch-delete.max-ids";
    static final int MAX_IDS_FALLBACK = 200;

    private final RequirementService requirementService;
    private final ConfigService configService;

    public RequirementBatchDeletion(RequirementService requirementService, ConfigService configService) {
        this.requirementService = requirementService;
        this.configService = configService;
    }

    public RequirementBatchDeleteResult delete(Long operatorId, long projectId, List<Long> ids, String remark) {
        if (ids == null || ids.isEmpty()) {
            throw new ServiceException(
                    "Select at least one requirement point to delete: tick the rows in the Requirements list first, "
                            + "then press \"Batch delete\".",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("requirement.batchDelete.none");
        }
        List<Long> unique = new ArrayList<>(new LinkedHashSet<>(ids));
        int limit = limit();
        if (unique.size() > limit) {
            throw new ServiceException(
                    "Selected " + unique.size() + " requirement points, but one batch deletes at most " + limit
                            + ": remove some rows from the selection and press \"Batch delete\" again,"
                            + " or raise " + MAX_IDS_KEY + " on the \"System Settings\" page.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("requirement.batchDelete.overLimit", unique.size(), limit);
        }
        List<Long> succeeded = new ArrayList<>();
        List<RequirementBatchDeleteFailure> failed = new ArrayList<>();
        for (Long id : unique) {
            try {
                RequirementInfo current = requirementService.get(id);
                if (current.projectId() == null || current.projectId() != projectId) {
                    failed.add(new RequirementBatchDeleteFailure(id,
                            "Requirement point " + id + " belongs to another project; nothing was deleted.",
                            "requirement.batchDelete.notInProject"));
                    continue;
                }
                requirementService.delete(operatorId, id);
                succeeded.add(id);
            } catch (ServiceException refusal) {
                failed.add(new RequirementBatchDeleteFailure(id, refusal.getMessage(), refusal.getMessageKey()));
            }
        }
        return new RequirementBatchDeleteResult(succeeded, failed);
    }

    private int limit() {
        String raw = configService.getValue(MAX_IDS_KEY, String.valueOf(MAX_IDS_FALLBACK));
        try {
            int value = Integer.parseInt(raw == null ? "" : raw.trim());
            return value > 0 ? value : MAX_IDS_FALLBACK;
        } catch (NumberFormatException dirty) {
            return MAX_IDS_FALLBACK;
        }
    }
}
