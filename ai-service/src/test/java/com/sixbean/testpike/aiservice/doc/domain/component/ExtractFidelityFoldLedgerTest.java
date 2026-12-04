package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.ExtractFidelityLedger.Entry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The fold ledger of the cross-document merge (batch preview, same-key
 * auto-merge) books into the fidelity face itself — tp_doc_extract_fidelity
 * gains one fold_ledger column, never a second ledger table. Plane doors that
 * fold nothing (single-document runs, spec/qa) land the column as null so the
 * legacy replay equality stays byte-identical for them.
 */
class ExtractFidelityFoldLedgerTest {

    private static final String LEDGER_A = "{\"before\":3,\"after\":2,\"mergedPairs\":1}";

    private static ExtractFidelityMeter meter() {
        ExtractFidelityMeter meter = new ExtractFidelityMeter();
        meter.record("doc-extract", 100, 40, 0);
        return meter;
    }

    private static Entry entry(String foldLedgerJson) {
        return foldLedgerJson == null
                ? ExtractFidelityLedger.entry(7L, "tok-7",
                        ExtractFidelityLedger.TASK_DOC_EXTRACT, 1000, 12, 3, 4, meter(),
                        9, 9, 120,
                        new PlaneLabels("doc-extract", "doc-extract-summary", "doc-extract-gap"),
                        null)
                : ExtractFidelityLedger.entry(7L, "tok-7",
                        ExtractFidelityLedger.TASK_DOC_EXTRACT, 1000, 12, 3, 4, meter(),
                        9, 9, 120,
                        new PlaneLabels("doc-extract", "doc-extract-summary", "doc-extract-gap"),
                        null, foldLedgerJson);
    }

    @Test
    void legacyDoorEntriesCarryNoFoldLedger() {
        assertNull(entry(null).foldLedgerJson(),
                "single-document and other-plane doors book the column as absent (zero drift)");
    }

    @Test
    void foldLedgerRoundTripsThroughTheColumn() {
        assertEquals(LEDGER_A, entry(LEDGER_A).foldLedgerJson());
    }

    @Test
    void foldOnlyChangeIsDetectedAsARealUpdate() {
        assertFalse(entry(null).equals(entry(LEDGER_A)),
                "a booked fold pair list is a real change — the replay check must see it");
    }

    @Test
    void insertAndDoorsPassTheFoldParameterThrough() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        ExtractFidelityLedgerStore store = new ExtractFidelityLedgerStore(jdbc);
        store.upsertIfChanged(entry(LEDGER_A));
        ArgumentCaptor<MapSqlParameterSource> params =
                ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc).update(contains("fold_ledger"), params.capture());
        assertEquals(LEDGER_A, params.getValue().getValue("foldLedgerJson"),
                "the fold ledger lands on the fidelity row through the same single seam");
    }
}
