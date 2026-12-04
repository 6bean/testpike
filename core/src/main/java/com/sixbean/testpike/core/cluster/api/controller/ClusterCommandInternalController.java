package com.sixbean.testpike.core.cluster.api.controller;

import com.sixbean.testpike.common.util.NumericFields;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.cluster.api.dto.ClusterCommandInput;
import com.sixbean.testpike.core.cluster.api.dto.ClusterCommandView;
import com.sixbean.testpike.core.cluster.domain.component.ClusterCommandRefusals;
import com.sixbean.testpike.core.cluster.domain.service.ClusterCommandService;
import com.sixbean.testpike.core.cluster.domain.service.ClusterEnrollTokenService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Cluster command queue internal interface (a; invoked by the admin management bridge and the API protocol entry).
 * Five thin-forwarding endpoints have zero business semantics (value domain, target gate, CAS transitions, and drain coordination are all in service, ClusterEnrollInternal).
 * Controller uses the same approach: enqueue/list are management plane, poll/progress/result are protocol plane.
 * poll dispatches in two forms: executorId means an executor already in the pool claims directly; tokenDigest means a machine waiting to join.
 * The API layer has already converted the plaintext token into a sha256 digest (core does not accept plaintext), and after parsing the token row id from the digest it proceeds.
 * Fingerprint-bound claim; if parsing fails, yield an empty set (an invalid token means no available command, and the observability plane must not crash).
 */
@RestController
@RequestMapping("/internal/cluster/commands")
public class ClusterCommandInternalController {

    private final ClusterCommandService commandService;
    private final ClusterEnrollTokenService enrollTokenService;

    public ClusterCommandInternalController(ClusterCommandService commandService,
                                            ClusterEnrollTokenService enrollTokenService) {
        this.commandService = commandService;
        this.enrollTokenService = enrollTokenService;
    }

    /** Enqueue dispatch (command type, target type, engine catalog, and token state are gated item by item in service). */
    @PostMapping("/enqueue")
    public Response<ClusterCommandView> enqueue(@RequestBody Map<String, Object> body) {
        ClusterCommandInput input = new ClusterCommandInput(
                str(body.get("commandType")), str(body.get("targetType")),
                nullableLong(body.get("targetId"), "targetId"), payload(body.get("payload")),
                str(body.get("operator")));
        return Response.builderSuccess(commandService.enqueue(input));
    }

    /** Command list (management-plane projection; targetExecutorId defaults to all). */
    @GetMapping
    public Response<List<ClusterCommandView>> list(
            @RequestParam(required = false) Long targetExecutorId) {
        return Response.builderSuccess(commandService.list(targetExecutorId));
    }

    /** Pull and claim (CAS 0→1; two forms: executorId direct claim, or tokenDigest plus fingerprint claim via the token row). */
    @PostMapping("/poll")
    public Response<List<ClusterCommandView>> poll(@RequestBody Map<String, Object> body) {
        int limit = body.get("limit") == null ? 5 : (int) asLong(body.get("limit"), "limit");
        Long executorId = nullableLong(body.get("executorId"), "executorId");
        if (executorId != null) {
            return Response.builderSuccess(commandService.pollClaimed(executorId, limit));
        }
        String tokenDigest = str(body.get("tokenDigest"));
        if (tokenDigest != null && !tokenDigest.isBlank()) {
            Long tokenId = enrollTokenService.resolveTokenIdByDigest(tokenDigest);
            if (tokenId == null) {
                return Response.builderSuccess(List.of());
            }
            return Response.builderSuccess(commandService.pollClaimedForEnroll(
                    tokenId, str(body.get("fingerprint")), limit));
        }
        throw ClusterCommandRefusals.claimerIdentityRequired(String.valueOf(body.keySet()));
    }

    /** Progress advance (1→2 idempotent refresh; step/message overwrite the node-card projection). */
    @PostMapping("/progress")
    public Response<Void> progress(@RequestBody Map<String, Object> body) {
        commandService.progress(asLong(body.get("commandId"), "commandId"),
                asLong(body.get("claimerId"), "claimerId"),
                str(body.get("step")), str(body.get("message")),
                str(body.get("tokenDigest")), str(body.get("fingerprint")));
        return Response.builderSuccess(null);
    }

    /** Receipt final state (2→3/4 with fault tolerance for 1→3/4; a successful scale-in releases the drain flag in the same transaction). */
    @PostMapping("/result")
    public Response<Void> result(@RequestBody Map<String, Object> body) {
        Object success = body.get("success");
        if (!(success instanceof Boolean flag)) {
            throw ClusterCommandRefusals.resultFlagRequired(String.valueOf(success));
        }
        commandService.complete(asLong(body.get("commandId"), "commandId"),
                asLong(body.get("claimerId"), "claimerId"),
                flag, str(body.get("resultDetail")),
                str(body.get("tokenDigest")), str(body.get("fingerprint")));
        return Response.builderSuccess(null);
    }

    /** Cancel only pending dispatch (already claimed cannot be canceled; plain-language rejection is in service). */
    @PostMapping("/{id}/revoke")
    public Response<Void> revoke(@PathVariable Long id) {
        commandService.revokePending(id);
        return Response.builderSuccess(null);
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /** Required numeric fields (missing or non-numeric yields a field-named rejection with recovery guidance; never a bare 500). */
    private static long asLong(Object value, String field) {
        Long parsed = nullableLong(value, field);
        if (parsed == null) {
            throw ClusterCommandRefusals.fieldRequired(field);
        }
        return parsed;
    }

    private static Long nullableLong(Object value, String field) {
        if (value == null) {
            return null;
        }
        Long parsed = NumericFields.parse(value);
        if (parsed == null) {
            throw ClusterCommandRefusals.fieldNotNumeric(field, value);
        }
        return parsed;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> payload(Object value) {
        return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }
}
