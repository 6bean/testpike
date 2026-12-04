package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The assembly window: reuse inside the window, revision-driven replacement
 * after it, one entry per project+actor pair, and the standing size held under
 * its cap.
 */
class ToolFcAssemblyCacheTest {

    private final Map<String, String> config = new HashMap<>();
    private final AtomicLong clock = new AtomicLong(1_000_000L);
    private final AtomicInteger loads = new AtomicInteger();

    @Test
    void aSecondReadInsideTheWindowSkipsTheCoreRoundTrip() {
        ToolFcAssemblyCache cache = cache();
        List<ToolFcAssemblyRemoteItem> first = cache.assembly(11L, null, loader("3:1000"));
        List<ToolFcAssemblyRemoteItem> second = cache.assembly(11L, null, loader("3:1000"));

        assertEquals(1, loads.get(), "one core read serves both calls");
        assertSame(first, second, "the second call answers with the held read");
        assertEquals(1, cache.stats().hits());
        assertEquals(1, cache.stats().misses(), "the opening read is the single miss");
    }

    @Test
    void anExpiredWindowRenewsAnUnchangedCatalogInsteadOfRebuilding() {
        ToolFcAssemblyCache cache = cache();
        cache.assembly(11L, null, loader("3:1000"));
        clock.addAndGet(61_000L);
        List<ToolFcAssemblyRemoteItem> refreshed = cache.assembly(11L, null, loader("3:1000"));

        assertEquals(2, loads.get(), "an expired window forces a fresh read");
        assertEquals("3:1000", refreshed.get(0).catalogRevision());
        assertEquals(1, cache.stats().revalidations(), "an unchanged catalog renews the entry");
        assertEquals(1, cache.stats().hits(), "the renewal is served as a hit");
        assertEquals(1, cache.stats().misses(), "only the opening read counts as a miss");
    }

    @Test
    void aMovedRevisionReplacesTheHeldRows() {
        ToolFcAssemblyCache cache = cache();
        cache.assembly(11L, null, loader("3:1000"));
        clock.addAndGet(61_000L);
        List<ToolFcAssemblyRemoteItem> replaced = cache.assembly(11L, null, loader("4:2000"));

        assertEquals("4:2000", replaced.get(0).catalogRevision());
        assertEquals(2, cache.stats().misses(), "the opening read plus the replaced one");
        assertEquals(0, cache.stats().revalidations(), "a moved revision is never a renewal");
    }

    @Test
    void projectsAndActorsKeepSeparateEntriesUnderTheCap() {
        config.put(ToolFcAssemblyCache.KEY_MAX_ENTRIES, "2");
        ToolFcAssemblyCache cache = cache();
        cache.assembly(11L, null, loader("1:100"));
        cache.assembly(11L, 5L, loader("1:100"));
        cache.assembly(12L, null, loader("1:100"));

        assertEquals(3, loads.get(), "each project+actor pair reads once");
        assertEquals(2, cache.stats().entries(), "the cap holds the standing size");
        assertEquals(1, cache.stats().evictions());
    }

    @Test
    void theWindowKeyIsReadOnEveryDecision() {
        config.put(ToolFcAssemblyCache.KEY_TTL_SECONDS, "1");
        ToolFcAssemblyCache cache = cache();
        cache.assembly(11L, null, loader("1:100"));
        clock.addAndGet(1_500L);
        cache.assembly(11L, null, loader("1:100"));

        assertEquals(2, loads.get(), "a shortened window applies to the next call");
    }

    private ToolFcAssemblyCache cache() {
        return new ToolFcAssemblyCache(config::get, clock::get);
    }

    private Supplier<List<ToolFcAssemblyRemoteItem>> loader(String revision) {
        return () -> {
            loads.incrementAndGet();
            return List.of(new ToolFcAssemblyRemoteItem(7L, "tool", 2, 1, "{}", 30000, false,
                    null, null, null, revision));
        };
    }
}
