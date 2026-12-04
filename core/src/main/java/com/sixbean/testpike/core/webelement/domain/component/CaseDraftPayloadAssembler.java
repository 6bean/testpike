package com.sixbean.testpike.core.webelement.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

/**
 * One failed request becomes one pending case-write draft body.
 *
 * <p>Two doors file such a card: the per-page network risk ledger (a failure
 * booked by a whole-site probe) and the survey try-it door (a failed test
 * request of one survey session). Both must speak the exact shape
 * {@code CaseWriteDraftStrategy.landCreate} consumes, so the assembly lives
 * here once and a caller only supplies the fact: which door observed it, the
 * verb, the address, the page, the cause line and whether the failure was the
 * environment (reset/timeout) or the product side.
 *
 * <p>Nothing here writes a case. The generic confirmation door still decides
 * whether a card ever becomes a case.
 */
@Component
public class CaseDraftPayloadAssembler {

    /** Case titles are length-checked downstream; keep the request line readable but bounded. */
    private static final int TITLE_MAX = 180;

    private final ObjectMapper mapper;

    public CaseDraftPayloadAssembler(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * One failed request as its observing door states it.
     *
     * @param origin the door that observed the failure, used verbatim in the card text
     * @param method request verb as observed
     * @param url request address as observed
     * @param pageUrl page the door was working on
     * @param cause the answer or the transport failure in display words
     * @param environment true for a reset/timeout class failure, false for a product-side answer
     */
    public record FailureFact(String origin, String method, String url, String pageUrl,
                              String cause, boolean environment) {
    }

    /** Proposal body in the landing strategy's own dialect (no second shape). */
    public ObjectNode payload(FailureFact fact) {
        String expectedResult = fact.environment()
                ? "重新发起该请求时目标服务连通、请求正常完成，不再出现连接中断或超时" // no-cjk-keep: draft card body is business content a reviewer reads and edits
                : "重新发起该请求应返回成功状态（HTTP 2xx），不再复现本次记录的失败：" + fact.cause(); // no-cjk-keep: draft card body is business content a reviewer reads and edits
        ObjectNode body = mapper.createObjectNode();
        body.put("title", clamp("验证接口失败处置：" + fact.method() + " " + fact.url())); // no-cjk-keep: draft card title is business content a reviewer reads and edits
        body.put("precondition", fact.origin() + "在页面 " + fact.pageUrl() + " 记录到失败请求：" + fact.method() + " " + fact.url() + "（" + fact.cause() + "）"); // no-cjk-keep: draft card body is business content a reviewer reads and edits
        body.put("expectedResult", expectedResult);
        ArrayNode steps = body.putArray("steps");
        steps.addObject()
                .put("description", "按本次记录重新发起请求：" + fact.method() + " " + fact.url()) // no-cjk-keep: draft card step text is business content a reviewer reads and edits
                .put("stepNo", 1)
                .put("isAssert", 0);
        steps.addObject()
                .put("description", "断言响应符合预期：" + expectedResult) // no-cjk-keep: draft card step text is business content a reviewer reads and edits
                .put("stepNo", 2)
                .put("isAssert", 1);
        return body;
    }

    /** Card headline the confirmation screen shows before the payload is opened. */
    public static String summary(FailureFact fact) {
        return fact.origin() + "失败记录转用例草案：" + fact.method() + " " + fact.url(); // no-cjk-keep: draft card headline is business content a reviewer reads
    }

    private static String clamp(String title) {
        return title.length() <= TITLE_MAX ? title : title.substring(0, TITLE_MAX - 3) + "...";
    }
}
