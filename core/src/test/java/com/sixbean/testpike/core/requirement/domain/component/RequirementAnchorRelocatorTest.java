package com.sixbean.testpike.core.requirement.domain.component;

import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.requirement.domain.component.RequirementAnchorRelocator.ChunkRow;
import com.sixbean.testpike.core.requirement.domain.component.RequirementAnchorRelocator.Match;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Locator behaviour for reattaching an adopted requirement onto a re-uploaded
 * document: verbatim containment wins, a trimmed excerpt still matches by its
 * leading fragment, an empty excerpt falls back to the stored chapter, and the
 * overlap locator honours the hot-updatable threshold.
 */
class RequirementAnchorRelocatorTest {

    private static RequirementAnchorRelocator relocator(String threshold) {
        ConfigCacheHolder holder = new ConfigCacheHolder();
        if (threshold != null) {
            holder.put(RequirementAnchorRelocator.KEY_SIMILARITY_THRESHOLD, threshold);
        }
        return new RequirementAnchorRelocator(new SystemConfigReader(holder));
    }

    private static ChunkRow chunk(long id, int seq, String chapter, String content) {
        return new ChunkRow(id, 900L, seq, chapter, content);
    }

    @Test
    void verbatimExcerptWinsOverEveryOtherCandidate() {
        Match match = relocator("0.6").locate(
                "提交订单后系统自动生成支付单",
                null,
                List.of(chunk(1L, 1, "下单", "用户在购物车选择商品并结算。"),
                        chunk(2L, 2, "支付", "提交订单后系统自动生成支付单，并回调通知。")));
        assertEquals(2L, match.chunkId());
        assertEquals(RequirementAnchorRelocator.STRATEGY_EVIDENCE, match.strategy());
    }

    @Test
    void trimmedExcerptMatchesThroughItsLeadingFragment() {
        Match match = relocator("0.6").locate(
                "提交订单后系统自动生成支付单，并回调通知相关业务方……",
                null,
                List.of(chunk(7L, 4, null, "提交订单后系统自动生成支付单，并回调通知相关业务方。")));
        assertEquals(7L, match.chunkId());
        assertEquals(RequirementAnchorRelocator.STRATEGY_EVIDENCE, match.strategy());
    }

    @Test
    void emptyExcerptFallsBackToTheStoredChapter() {
        Match match = relocator("0.6").locate(
                null,
                "支付",
                List.of(chunk(1L, 1, "下单", "结算流程说明"),
                        chunk(3L, 3, "支付", "支付单生成说明"),
                        chunk(4L, 4, "支付", "退款说明")));
        assertEquals(3L, match.chunkId());
        assertEquals(RequirementAnchorRelocator.STRATEGY_CHAPTER, match.strategy());
    }

    @Test
    void similarityLocatorHonoursTheConfiguredThreshold() {
        List<ChunkRow> pool = List.of(chunk(9L, 1, "其他",
                "订单提交以后系统会生成支付单据并通知相关业务"));
        assertNull(relocator("0.95").locate("提交订单后系统自动生成支付单", null, pool));
        Match match = relocator("0.3").locate("提交订单后系统自动生成支付单", null, pool);
        assertEquals(9L, match.chunkId());
        assertEquals(RequirementAnchorRelocator.STRATEGY_SIMILARITY, match.strategy());
    }

    @Test
    void dirtyThresholdRowFallsBackToTheFactoryDefault() {
        assertEquals(0.6, relocator("not-a-number").threshold());
        assertEquals(0.6, relocator("0").threshold());
        assertEquals(0.6, relocator(null).threshold());
        assertEquals(0.4, relocator("0.4").threshold());
    }
}
