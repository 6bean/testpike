package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.appauto.api.dto.AppautoWxMockLlmRequest;
import com.sixbean.testpike.core.appauto.api.dto.AppautoWxMockPruneResult;
import com.sixbean.testpike.core.appauto.api.dto.AppautoWxMockRequest;
import com.sixbean.testpike.core.appauto.api.dto.AppautoWxMockView;
import com.sixbean.testpike.core.appauto.domain.component.AppautoConfigReader;
import com.sixbean.testpike.core.appauto.domain.component.AppautoWxMockGenKitGate;
import com.sixbean.testpike.core.appauto.domain.service.AppautoWxMockService;
import com.sixbean.testpike.core.appauto.infrastructure.remote.client.AiServiceWxMockClient;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;


@Service
public class AppautoWxMockServiceImpl implements AppautoWxMockService {

    private final AppautoConfigReader configReader;
    private final AiServiceWxMockClient wxMockClient;
    private final AppautoWxMockGenKitGate genKitGate;

    public AppautoWxMockServiceImpl(AppautoConfigReader configReader,
                                    AiServiceWxMockClient wxMockClient,
                                    AppautoWxMockGenKitGate genKitGate) {
        this.configReader = configReader;
        this.wxMockClient = wxMockClient;
        this.genKitGate = genKitGate;
    }

    @Override
    public AppautoWxMockView generate(AppautoWxMockRequest request) {
        if (!configReader.wxMockEnabled()) {
            throw new ServiceException(DenialGuidanceFrame.switchClosedFeature("appauto.wxMock",
                    AppautoConfigReader.KEY_WX_MOCK), BizErrorCode.FORBIDDEN);
        }
        if (request == null || request.projectId() == null) {
            throw new ServiceException("The mini-program mock run is missing its project id (it"
                    + " anchors model routing and cost ownership) - start the generation from the"
                    + " \"Project environment\" page of that mini-program project and retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.wxmock.err.projectRequired");
        }
        if (request.apiPath() == null || request.apiPath().isBlank()) {
            throw new ServiceException("The mini-program mock run is missing the API path (the"
                    + " url of wx.request) - fill in the API path in the mock generation form on"
                    + " the \"Project environment\" page first, then generate the data set",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.wxmock.err.apiPathRequired");
        }
        if (request.contract() == null || request.contract().isEmpty()) {
            throw new ServiceException("The mini-program mock run is missing its API contract"
                    + " sample (no model calls are spent without a contract) - paste the"
                    + " request/response field definitions into the mock generation form on the"
                    + " \"Project environment\" page first, then generate the mock data set",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.wxmock.err.contractRequired");
        }
        Map<String, Object> draft = wxMockClient.generate(new AppautoWxMockLlmRequest(
                request.projectId(), request.apiPath().trim(), request.method(),
                request.contract(), genKitGate.randomFamilyManifest()));
        List<Map<String, Object>> mocks = requireMockRows(draft);
        AppautoWxMockPruneResult pruned = genKitGate.prune(mocks);
        if (pruned.kept().isEmpty()) {
            throw new ServiceException("The model produced " + pruned.pruned() + " mock scenarios"
                    + " whose ID-card check digits are all invalid ("
                    + String.join("; ", pruned.reasons()) + ") - this data set is unusable; retry,"
                    + " or let the contract fields use the placeholder form"
                    + " ${gen.idCard(seed=number)} so GenKit generates real numbers",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.wxmock.err.idCardAllPruned",
                            String.valueOf(pruned.pruned()), String.join("; ", pruned.reasons()));
        }
        return new AppautoWxMockView(pruned.kept(), pruned.pruned(), pruned.reasons());
    }

    
    private List<Map<String, Object>> requireMockRows(Map<String, Object> draft) {
        Object node = draft == null ? null : draft.get("mocks");
        if (!(node instanceof List<?> list) || list.isEmpty()) {
            throw new ServiceException("The model produced no mock scenarios (the answer carries"
                    + " no mocks data set, or it is empty) - check on the \"Project environment\""
                    + " page that the contract sample is complete, or retry later",
                    BizErrorCode.AI_FORMAT_ERROR)
                    .withMessageKey("appauto.wxmock.err.mocksMissing");
        }
        for (Object row : list) {
            if (!(row instanceof Map)) {
                throw new ServiceException("A mock scenario in the model answer is not a JSON"
                        + " object (the scenario shape is incomplete) - this generation is"
                        + " discarded; retry on the \"Project environment\" page or check the"
                        + " contract sample", BizErrorCode.AI_FORMAT_ERROR)
                        .withMessageKey("appauto.wxmock.err.mockRowNotObject");
            }
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> mocks = (List<Map<String, Object>>) list;
        return mocks;
    }
}
