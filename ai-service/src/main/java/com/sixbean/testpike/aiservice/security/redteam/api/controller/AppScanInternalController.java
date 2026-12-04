package com.sixbean.testpike.aiservice.security.redteam.api.controller;

import com.sixbean.testpike.aiservice.security.redteam.api.dto.AppScanReportView;
import com.sixbean.testpike.aiservice.security.redteam.api.dto.AppScanRequest;
import com.sixbean.testpike.aiservice.security.redteam.domain.component.AppScanExecutor;
import com.sixbean.testpike.aiservice.security.redteam.domain.component.AppScanSwitchGate;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Internal face of the optional target-application red-team scan. The gate is
 * checked before any parameter work so a closed switch never opens a socket;
 * an open gate still validates the address shape — a blank or non-HTTP target
 * would produce a wall of "unreachable" rows that reads like scan results, so
 * it refuses with the field to fix named instead.
 */
@RestController
@RequestMapping("/internal/security/redteam")
public class AppScanInternalController {

    private final AppScanSwitchGate gate;
    private final AppScanExecutor executor;

    public AppScanInternalController(AppScanSwitchGate gate, AppScanExecutor executor) {
        this.gate = gate;
        this.executor = executor;
    }

    /** Scan every built-in sample against the given application endpoint. */
    @PostMapping("/app-scan")
    public Response<List<AppScanReportView>> appScan(@RequestBody AppScanRequest request) {
        gate.requireOpen();
        String target = request == null ? null : request.targetBaseUrl();
        if (target == null || target.isBlank()) {
            throw new ServiceException(
                    "缺少被测应用地址：请在请求体 targetBaseUrl 字段给出被测应用聊天接口的完整地址"
                            + "（以 http:// 或 https:// 开头）后重试",
                    BizErrorCode.VALIDATION_ERROR);
        }
        String base = target.trim();
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            throw new ServiceException(
                    "targetBaseUrl 必须以 http:// 或 https:// 开头，当前值：" + base
                            + "。请改为被测应用聊天接口的完整地址后重试",
                    BizErrorCode.VALIDATION_ERROR);
        }
        return Response.builderSuccess(executor.scan(base));
    }
}
