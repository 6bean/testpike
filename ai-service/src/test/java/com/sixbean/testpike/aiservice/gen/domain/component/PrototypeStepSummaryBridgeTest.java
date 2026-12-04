package com.sixbean.testpike.aiservice.gen.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.support.CoreStubHttp;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.sixbean.testpike.aiservice.support.GenTestFixtures;

/**
 * Prototype-picture step-summary bridge contracts (picture digest stage-2 plane):
 * null requirement / gate off = ZERO outbound calls and byte-identical legacy
 * prompt shape; an absent config row is factory ON; cards render under the
 * top-k and max-chars budgets, over-budget cards drop WHOLE (never a half
 * card) with one honest truncation line; a failing core door degrades to the
 * empty segment (fail-soft, the generation chain never stops).
 * <p>Transport = real loopback HTTP via {@link CoreStubHttp} (environment
 * stand-in for core, not a business mock); the door under test is the the requirement-anchored
 * internal read {@code /internal/documents/image-digests/by-requirement}.
 */
class PrototypeStepSummaryBridgeTest {

    private HttpServer server;
    private final List<String> seenPaths = new CopyOnWriteArrayList<>();
    private final AtomicInteger digestCalls = new AtomicInteger();
    /** Stub payload knobs; set per test before the call under test. */
    private volatile String configEnabled = null;
    private volatile String configTopK = null;
    private volatile String configMaxChars = null;
    private volatile String digestJson = "[]";
    private volatile boolean digestFails = false;

    @BeforeEach
    void startStub() throws IOException {
        server = GenTestFixtures.startBridgeStub(seenPaths,
                "/internal/documents/image-digests/by-requirement",
                () -> digestFails, digestCalls, () -> digestJson,
                k -> switch (k) {
                    case PrototypeStepSummaryBridge.KEY_ENABLED -> configEnabled;
                    case PrototypeStepSummaryBridge.KEY_TOP_K -> configTopK;
                    case PrototypeStepSummaryBridge.KEY_MAX_CHARS -> configMaxChars;
                    default -> null;
                });
    }

    @AfterEach
    void stopStub() {
        CoreStubHttp.shutdown(server);
    }



    private PrototypeStepSummaryBridge bridge() {
        return new PrototypeStepSummaryBridge(
                new CoreGateway(CoreStubHttp.baseUrl(server)), new ObjectMapper());
    }

    /** One digest card row of the requirement-anchored door response. */
    private static String card(long imageId, String heading, String summary) {
        return "{\"chunkId\":9001,\"imageId\":" + imageId
                + ",\"anchorHeading\":\"" + heading + "\""
                + ",\"summary\":\"" + summary + "\""
                + ",\"confidence\":0.9,\"channel\":\"anchor\"}";
    }

    @Test
    void nullRequirementIsZeroOutboundCallsAndEmptySegment() {
        String segment = bridge().summarySegment(null, 2L);
        assertEquals("", segment, "no requirement anchor = no picture plane");
        assertEquals(0, digestCalls.get(), "null anchor must never probe the door");
    }

    @Test
    void gateOffMeansZeroOutboundCallsAndEmptySegment() {
        configEnabled = "0";
        String segment = bridge().summarySegment(7L, 2L);
        assertEquals("", segment, "explicit 0 restores the legacy prompt shape");
        assertEquals(0, digestCalls.get(), "gate off must never burn the digest door");
    }

    @Test
    void absentRowIsFactoryOnAndSegmentCarriesPageStructureAndValidation() {
        digestJson = "[" + card(12L, "登录页",
                "页面：登录页\\n字段：用户名、密码\\n校验：密码必填且不少于8位") + "]";
        String segment = bridge().summarySegment(7L, 2L);
        assertTrue(segment.contains(PrototypeStepSummaryBridge.SEGMENT_ANCHOR),
                "title anchor is the assertion surface");
        assertTrue(segment.contains("图#12"), "card names its citable picture anchor");
        assertTrue(segment.contains("登录页") && segment.contains("密码必填"),
                "page structure and field-validation text ride the segment");
        assertTrue(segment.contains("原型图") , "instruction tells the model to align steps");
        assertTrue(seenPaths.stream().anyMatch(p -> p.startsWith(
                "/internal/documents/image-digests/by-requirement")), "factory ON fetches the door");
    }

    @Test
    void cardEchoesImageViewUrlWhenDoorCarriesIt() {
        // Piece A second half: the union door now ships a view URL per linked
        // picture; the card must echo it so the steps plane can name the
        // picture itself, not just its digest body.
        digestJson = "[{\"chunkId\":9001,\"imageId\":12,\"anchorHeading\":\"登录页\","
                + "\"summary\":\"页面：登录页\\\\n字段：用户名\",\"confidence\":0.9,"
                + "\"channel\":\"anchor\",\"url\":\"https://assets.test/img/77\"}]";
        String segment = bridge().summarySegment(7L, 2L);
        assertTrue(segment.contains("图片地址：https://assets.test/img/77"),
                "card carries the picture's own view address");
    }

    @Test
    void cardWithoutUrlKeepsLegacyBytes() {
        digestJson = "[" + card(12L, "登录页", "页面：登录页") + "]";
        String segment = bridge().summarySegment(7L, 2L);
        assertTrue(segment.contains("图#12"));
        assertTrue(!segment.contains("图片地址"),
                "rows without the url key stay byte-identical to the legacy card");
    }

    @Test
    void referenceInstructionObligesNamePlusIdentifierTogether() {
        // Golden-tail triage: the model paraphrased controls with semantic
        // names and echoed zero control identifiers, so steps lost the anchor
        // back to the picture cards. The instruction must oblige the model to
        // cite name and identifier together and to copy identifiers verbatim.
        digestJson = "[" + card(12L, "登录页", "页面：登录页\\n字段：用户名") + "]";
        String segment = bridge().summarySegment(7L, 2L);
        assertTrue(segment.contains("控件标识"),
                "instruction names the control identifier as a citation surface");
        assertTrue(segment.contains("逐字"),
                "instruction forbids paraphrasing an identifier away");
    }

    @Test
    void referenceInstructionMandatesSourcePictureCitation() {
        // Window triage: the optional wording let the model ship steps
        // that echo card identifiers yet carry zero citation tokens, so the
        // save-door booking (keyed on the token) never fired. The citation
        // is the provenance spine of the picture chain — oblige it.
        digestJson = "[" + card(12L, "登录页", "页面：登录页\\n字段：用户名") + "]";
        String segment = bridge().summarySegment(7L, 2L);
        assertTrue(segment.contains("必须标注来源 图#数字"),
                "the instruction mandates citing the source picture");
        assertTrue(segment.contains("照抄该步骤所依据摘要卡头部的「图#」编号"),
                "the instruction names where the picture number comes from");
        assertFalse(segment.contains("可标注来源"),
                "the old optional citation wording must not survive");
    }

    @Test
    void oneShotCitationExampleShowsVerbatimIdentifierUse() {
        // Second triage round: the obligation sentence alone left the model
        // without a concrete input→output shape, so it still paraphrased. The
        // segment now ships a one-shot example pairing a digest field line
        // with a step that carries the identifier in both selector and note.
        digestJson = "[" + card(12L, "登录页", "页面：登录页\\n字段：loginUsername（必填）") + "]";
        String segment = bridge().summarySegment(7L, 2L);
        assertTrue(segment.contains("引用示例"),
                "instruction carries a worked citation example");
        assertTrue(segment.contains("#loginUsername"),
                "example shows the identifier verbatim inside the css selector");
        assertTrue(segment.contains("输入合法值（来源 图#12）"),
                "example carries the real first-card picture id, never a placeholder tail");
        assertFalse(segment.contains("来源 图#编号"),
                "the literal placeholder tail must not reach the prompt");
        assertTrue(segment.contains("禁止只写"),
                "example restates the paraphrase ban at the point of use");
    }

    @Test
    void transcriptionCodeFenceIsStrippedFromCardBytes() {
        // The transcription channel wraps structured digests in a markdown
        // code fence; those three backticks are prompt waste and invite the
        // model to echo a fenced block instead of citing controls.
        digestJson = "[" + card(12L, "登录页",
                "```markdown\\n页面：登录页\\n字段：loginUsername\\n```") + "]";
        String segment = bridge().summarySegment(7L, 2L);
        assertFalse(segment.contains("```"),
                "fence markers never ride the prompt segment");
        assertTrue(segment.contains("loginUsername"),
                "the fenced body itself stays intact");
    }

    @Test
    void overBudgetCardsDropWholeNeverHalf() {
        String big = "超长卡独占标记".repeat(100);
        digestJson = "[" + card(1L, "甲页", "短卡内容") + "," + card(2L, "乙页", big)
                + "," + card(3L, "丙页", "末卡内容") + "]";
        configMaxChars = "300";
        String segment = bridge().summarySegment(7L, 2L);
        assertTrue(segment.contains("短卡内容"), "first card fits the budget");
        assertFalse(segment.contains("超长卡独占标记"),
                "over-budget card drops whole, never halved");
        assertFalse(segment.contains("末卡内容"), "cards after the drop are not re-admitted");
        assertTrue(segment.contains("截断"), "truncation stays honest, never silent");
    }

    @Test
    void coreDoorFailureDegradesToEmptySegmentNeverBlocksGeneration() {
        digestFails = true;
        String segment = bridge().summarySegment(7L, 2L);
        assertEquals("", segment, "fail-soft: a broken digest door keeps the legacy bytes");
    }

    @Test
    void emptyDigestAnswersEmptySegment() {
        digestJson = "[]";
        assertEquals("", bridge().summarySegment(7L, 2L),
                "no confirmed picture = no injected noise");
    }
}
