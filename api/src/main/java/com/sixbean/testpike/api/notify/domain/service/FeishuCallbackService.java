package com.sixbean.testpike.api.notify.domain.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.api.notify.domain.component.CallbackDecision;
import com.sixbean.testpike.api.notify.domain.component.CallbackRateLimiter;
import com.sixbean.testpike.api.notify.domain.component.FeishuCallbackVerifier;
import com.sixbean.testpike.api.notify.domain.component.NonceReplayGuard;
import com.sixbean.testpike.api.notify.infrastructure.remote.client.NotificationReadClient;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.idempotent.IdempotentGuard;
import com.sixbean.testpike.common.notify.ReadTokenSigner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Consumer;


public class FeishuCallbackService {

    private static final Logger log = LoggerFactory.getLogger(FeishuCallbackService.class);

    private final FeishuCallbackVerifier verifier;
    private final NonceReplayGuard replayGuard;
    private final IdempotentGuard idempotentGuard;
    private final NotificationReadClient readClient;
    private final Consumer<String> deniedAuditor;
    private final CallbackRateLimiter rateLimiter;
    private final ObjectMapper mapper = new ObjectMapper();

    public FeishuCallbackService(FeishuCallbackVerifier verifier, NonceReplayGuard replayGuard,
                                 IdempotentGuard idempotentGuard, NotificationReadClient readClient,
                                 Consumer<String> deniedAuditor, CallbackRateLimiter rateLimiter) {
        this.verifier = verifier;
        this.replayGuard = replayGuard;
        this.idempotentGuard = idempotentGuard;
        this.readClient = readClient;
        this.deniedAuditor = deniedAuditor;
        this.rateLimiter = rateLimiter;
    }

    
    public void handle(String rawBody, String ts, String nonce, String sig, String ip) {
        CallbackDecision budget = rateLimiter.tryAcquire(ip == null ? "unknown" : ip);
        if (!budget.allowed()) {
            throw new ServiceException(budget.message(), BizErrorCode.RATE_LIMITED);
        }
        if (!verifier.verifyTimestamp(ts)) {
            deny("Timestamp missing or outside the +/- 5 minute tolerance", ts, nonce);
        }
        if (!verifier.verify(ts, nonce, rawBody, sig)) {
            deny("Callback signature verification failed (key mismatch, tampered body or encrypt key not configured)", ts, nonce);
        }
        if (!replayGuard.firstSeen(nonce)) {
            deny("Nonce replay (the same random value arrived twice)", ts, nonce);
        }
        JsonNode body = parse(rawBody, ts, nonce);
        String eventId = body.path("event_id").asText("");
        JsonNode action = body.path("action_value");
        String tokenPayload = action.path("payload").asText("");
        String tokenSig = action.path("sig").asText("");
        if (eventId.isBlank() || tokenPayload.isBlank()) {
            deny("Callback body carries no event_id or button value", ts, nonce);
        }
        if (!ReadTokenSigner.verify(tokenPayload, tokenSig, verifier.encryptKey())) {
            deny(403, "Read-token signature mismatch (payload and signature disagree = forged or tampered)", ts, nonce);
        }
        long[] bound = parseToken(tokenPayload, ts, nonce);
        long notificationId = bound[0];
        long userId = bound[1];
        idempotentGuard.execute("feishu-cb:" + eventId, () -> {
            readClient.markRead(notificationId, userId);
            return null;
        });
        log.info("Feishu callback marked read notificationId={} userId={} eventId={}",
                notificationId, userId, eventId);
    }

    private JsonNode parse(String rawBody, String ts, String nonce) {
        try {
            return mapper.readTree(rawBody == null ? "" : rawBody);
        } catch (Exception e) {
            deny(400, "Callback body is not valid JSON", ts, nonce);
            throw new IllegalStateException("unreachable");
        }
    }

    private long[] parseToken(String payload, String ts, String nonce) {
        String[] parts = payload.split(":");
        try {
            if (parts.length != 3) {
                throw new NumberFormatException("segments");
            }
            return new long[]{Long.parseLong(parts[0]), Long.parseLong(parts[1])};
        } catch (NumberFormatException e) {
            deny(400, "Malformed read token (expected notificationId:recipientId:timestamp)", ts, nonce);
            throw new IllegalStateException("unreachable");
        }
    }

    
    private void deny(String reason, String ts, String nonce) {
        deny(401, reason, ts, nonce);
    }

    
    private void deny(int httpCode, String reason, String ts, String nonce) {
        try {
            deniedAuditor.accept(reason + " (ts=" + ts + " nonce=" + nonce + ")");
        } catch (RuntimeException ex) {
            log.warn("Feishu callback denial audit write failed (the denial itself still stands): {}", ex.getMessage());
        }
        int bizCode = switch (httpCode) {
            case 400 -> BizErrorCode.VALIDATION_ERROR;
            case 403 -> BizErrorCode.FORBIDDEN;
            default -> BizErrorCode.UNAUTHORIZED;
        };
        throw new ServiceException("Callback validation failed: " + reason, bizCode);
    }
}
