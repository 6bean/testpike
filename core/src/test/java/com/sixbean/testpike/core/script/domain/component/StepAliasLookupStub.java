package com.sixbean.testpike.core.script.domain.component;

import com.sixbean.testpike.core.apitest.api.dto.StepAliasInfo;
import com.sixbean.testpike.core.apitest.api.dto.StepAliasInput;
import com.sixbean.testpike.core.apitest.domain.service.StepAliasService;

import java.util.List;
import java.util.Set;

/**
 * Alias lookup only: the manual-edit validator consumes nothing else, so the
 * other operations stay unsupported instead of pretending to work.
 */
final class StepAliasLookupStub implements StepAliasService {

    @Override
    public StepAliasInfo create(Long operatorId, StepAliasInput input) {
        throw new UnsupportedOperationException("alias creation is not part of the validator");
    }

    @Override
    public StepAliasInfo update(Long operatorId, long aliasId, String kind, String target,
                                String ownerRef) {
        throw new UnsupportedOperationException("alias update is not part of the validator");
    }

    @Override
    public void delete(Long operatorId, long aliasId) {
        throw new UnsupportedOperationException("alias deletion is not part of the validator");
    }

    @Override
    public List<StepAliasInfo> list(long projectId) {
        return List.of();
    }

    @Override
    public StepAliasInfo find(long aliasId) {
        return null;
    }

    @Override
    public Set<String> aliasNames(long projectId) {
        return Set.of();
    }
}
