package com.sixbean.testpike.core.appauto.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.NumericFields;
import com.sixbean.testpike.core.appauto.domain.service.AppautoTakeoverService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;


@RestController
@RequestMapping("/internal/appauto/takeover/input")
public class AppautoTakeoverInputInternalController {

    private final AppautoTakeoverService takeoverService;

    public AppautoTakeoverInputInternalController(AppautoTakeoverService takeoverService) {
        this.takeoverService = takeoverService;
    }

    @PostMapping("/enqueue")
    @SuppressWarnings("unchecked")
    public Response<Map<String, Object>> enqueue(@RequestBody Map<String, Object> body) {
        Object commands = body.get("commands");
        if (!(commands instanceof List<?> list)) {
            throw new ServiceException("Takeover input enqueue requires a non-empty commands list; add at least one command to the request body and retry (commands array)",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.takeover.input.err.commandsRequired");
        }
        long requestId = readLong(body.get("requestId"), "requestId",
                "appauto.takeover.input.err.missingRequestId");
        long operatorId = readLong(body.get("operatorId"), "operatorId",
                "appauto.takeover.input.err.missingOperatorId");
        takeoverService.enqueueInput(requestId, operatorId, (List<Map<String, Object>>) list);
        return Response.builderSuccess(Map.of("accepted", list.size()));
    }

    @PostMapping("/poll")
    public Response<List<Map<String, Object>>> poll(@RequestBody Map<String, Object> body) {
        Long rawLimit = readLong(body.get("limit"), "limit", null);
        int limit = rawLimit == null ? 10 : rawLimit.intValue();
        long executorId = readLong(body.get("executorId"), "executorId",
                "appauto.takeover.input.err.missingExecutorId");
        Long requestId = readLong(body.get("requestId"), "requestId", null);
        if (requestId != null) {
            return Response.builderSuccess(takeoverService.pollInputCommands(requestId,
                    executorId, limit));
        }
        return Response.builderSuccess(takeoverService.pollInputCommandsForExecutor(executorId, limit));
    }

    /**
     * Reads a protocol id field. A null {@code missingKey} marks the field optional: absent values
     * come back as null, while malformed ones are rejected the same way for optional and required
     * fields, so a caller can never mistake a garbled id for an absent one.
     */
    private static Long readLong(Object value, String field, String missingKey) {
        if (value == null) {
            if (missingKey == null) {
                return null;
            }
            throw new ServiceException("Takeover input request is missing the " + field
                    + " field; check the request body and retry with an unquoted number (numeric id field)",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey(missingKey);
        }
        Long parsed = NumericFields.parse(value);
        if (parsed == null) {
            throw new ServiceException("Takeover input request carries a non-numeric " + field
                    + " value; check the request body and retry with an unquoted number (numeric id field)",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.takeover.input.err.nonNumeric", field, String.valueOf(value));
        }
        return parsed;
    }
}
