package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigInts;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Short-lived reuse of one project+actor FC assembly read, so a multi-round
 * turn pays the core round trip once instead of once per round.
 * <p>Invalidation is driven by the catalog revision core stamps on every
 * assembly row ({@code count:max(updated_at)}): when the window has expired the
 * read is refreshed and compared — an unchanged revision just renews the entry,
 * a moved revision replaces it, so a catalog edit reaches the next turn instead
 * of waiting for the window to run out.
 * <p>Bounded resources: the map is access-ordered and capped by
 * {@link #KEY_MAX_ENTRIES} (least recently used entry leaves first), every entry
 * carries the window from {@link #KEY_TTL_SECONDS}, and {@link #stats()} reports
 * the standing size so growth would be visible as a number. Both keys are read
 * on every decision — no local copy, so an edit applies to the next assembly.
 */
@Component
public class ToolFcAssemblyCache {

    /** Config key: seconds one assembly read stays reusable. */
    public static final String KEY_TTL_SECONDS = "ai.tool.catalog-cache-ttl-seconds";
    /** Config key: max project+actor entries held at once. */
    public static final String KEY_MAX_ENTRIES = "ai.tool.catalog-cache-max-entries";

    static final int DEFAULT_TTL_SECONDS = 60;
    static final int DEFAULT_MAX_ENTRIES = 200;

    private final Function<String, String> config;
    private final LongSupplier clock;
    private final Map<String, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);

    private long hits;
    private long misses;
    private long revalidations;
    private long evictions;

    @Autowired
    public ToolFcAssemblyCache(CoreGateway coreGateway) {
        this(coreGateway::getSysConfig, System::currentTimeMillis);
    }

    ToolFcAssemblyCache(Function<String, String> config, LongSupplier clock) {
        this.config = config;
        this.clock = clock;
    }

    /**
     * Assembly rows for one project+actor: inside the window the previous read
     * is served, otherwise {@code loader} supplies a fresh read whose revision
     * decides between renewing the entry and replacing it.
     */
    public List<ToolFcAssemblyRemoteItem> assembly(long projectId, Long actorId,
                                                   Supplier<List<ToolFcAssemblyRemoteItem>> loader) {
        String key = projectId + ":" + (actorId == null ? 0L : actorId);
        int ttlSeconds = SysConfigInts.positiveInt(config.apply(KEY_TTL_SECONDS), DEFAULT_TTL_SECONDS);
        int maxEntries = SysConfigInts.positiveInt(config.apply(KEY_MAX_ENTRIES), DEFAULT_MAX_ENTRIES);
        long now = clock.getAsLong();
        Entry held = entries.get(key);
        if (held != null && now - held.fetchedAtMillis() < ttlSeconds * 1000L) {
            synchronized (entries) {
                hits++;
            }
            return held.items();
        }
        List<ToolFcAssemblyRemoteItem> fresh = List.copyOf(loader.get());
        String revision = revisionOf(fresh);
        synchronized (entries) {
            if (held != null && Objects.equals(held.revision(), revision)) {
                revalidations++;
                hits++;
            } else {
                misses++;
            }
            entries.put(key, new Entry(fresh, revision, now));
            evictOver(maxEntries);
        }
        return fresh;
    }

    /** Least recently used entries leave until the standing size fits the cap. */
    private void evictOver(int maxEntries) {
        Iterator<String> oldest = entries.keySet().iterator();
        while (entries.size() > maxEntries && oldest.hasNext()) {
            oldest.next();
            oldest.remove();
            evictions++;
        }
    }

    /**
     * Catalog revision carried by one read. Every row stamps the same value;
     * an empty read (or a peer that does not stamp one) folds to a constant so
     * the comparison stays stable instead of flipping on every refresh.
     */
    static String revisionOf(List<ToolFcAssemblyRemoteItem> items) {
        for (ToolFcAssemblyRemoteItem item : items) {
            if (item.catalogRevision() != null && !item.catalogRevision().isBlank()) {
                return item.catalogRevision();
            }
        }
        return "0:0";
    }

    /** Observable standing state (bounded map: the size is the growth signal). */
    public Stats stats() {
        synchronized (entries) {
            return new Stats(entries.size(), hits, misses, revalidations, evictions);
        }
    }

    record Entry(List<ToolFcAssemblyRemoteItem> items, String revision, long fetchedAtMillis) {
    }

    public record Stats(int entries, long hits, long misses, long revalidations, long evictions) {
    }
}
