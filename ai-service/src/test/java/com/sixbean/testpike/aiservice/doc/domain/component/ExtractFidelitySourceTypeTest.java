package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.ExtractFidelityLedger.Entry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Material provenance on the fidelity account (DOCX/IMG batch, image-document
 * chain): every extraction generation must book WHICH material it read —
 * a transcribed image or a rasterized PDF is never accounted as if a
 * human-typed document were read natively. The tp_doc_extract_fidelity
 * source_type column is pinned by a CHECK (native-text / vision-transcribe /
 * ocr-transcribe / raster-pdf); the ledger entry carries the value at its
 * tail component, the storage door books it, and the replay check treats a
 * provenance change as a real change (a correction must never be swallowed
 * by numeric equality) while an identical provenance stays zero-write.
 */
class ExtractFidelitySourceTypeTest {

    private static final long DOC = 9085L;
    private static final String TOKEN = "gen-source-type-001";
    private static final String TASK_TYPE = ExtractFidelityLedger.TASK_DOC_EXTRACT;

    private static final PlaneLabels LABELS =
            new PlaneLabels("extract-plane", "summary-plane", "gap-plane");

    private static Entry entry(String sourceType) {
        ExtractFidelityMeter meter = new ExtractFidelityMeter();
        meter.record(LABELS.extractPlane(), 6_000, 1_200, 0);
        return ExtractFidelityLedger.entry(DOC, TOKEN, TASK_TYPE, 12_000, 60, 4,
                12, meter, 30, 28, 6_000, LABELS, sourceType);
    }

    // ---- the mapping face (zero door, zero model) ----

    @Test
    void absentRouteBooksNativeText() {
        // A row that was never machine-transcribed read its material as
        // uploaded: the honest default is native-text, not a null face.
        assertEquals(ExtractFidelityLedger.SOURCE_NATIVE_TEXT,
                ExtractFidelityLedger.sourceTypeOf(null));
        assertEquals(ExtractFidelityLedger.SOURCE_NATIVE_TEXT,
                ExtractFidelityLedger.sourceTypeOf("  "));
    }

    @Test
    void transcriberLegRoutesMapThroughUnchanged() {
        // The ledger vocabulary equals the tp_document.transcribe_route
        // vocabulary (the two CHECK sets share the three machine legs) —
        // no second alias list may drift here.
        assertEquals("raster-pdf", ExtractFidelityLedger.sourceTypeOf("raster-pdf"));
        assertEquals("vision-transcribe", ExtractFidelityLedger.sourceTypeOf("vision-transcribe"));
        assertEquals("ocr-transcribe", ExtractFidelityLedger.sourceTypeOf("ocr-transcribe"));
    }

    @Test
    void entryCarriesSourceTypeAsTailComponent() {
        assertEquals("raster-pdf", entry("raster-pdf").sourceType());
        assertEquals(ExtractFidelityLedger.SOURCE_NATIVE_TEXT,
                entry(ExtractFidelityLedger.SOURCE_NATIVE_TEXT).sourceType());
    }

    // ---- storage door (mocked jdbc = infrastructure isolation, L2 posture) ----

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final ExtractFidelityLedgerStore underTest = new ExtractFidelityLedgerStore(jdbc);

    @Test
    void firstBookLandsTheSourceTypeColumn() {
        when(jdbc.query(contains("SELECT"), any(MapSqlParameterSource.class),
                any(org.springframework.jdbc.core.RowMapper.class)))
                .thenReturn(List.of());
        assertTrue(underTest.upsertIfChanged(entry("raster-pdf")));
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> captor =
                ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc).update(sql.capture(), captor.capture());
        assertTrue(sql.getValue().contains("source_type"),
                "the insert face must name the provenance column");
        assertEquals("raster-pdf", captor.getValue().getValue("sourceType"));
    }

    @Test
    void replayedRasterPdfBookWritesNothing() {
        // RED anchor: the same raster-pdf generation replayed byte-for-byte
        // is a zero-write (R28) — provenance participates in the identity
        // of the accounted face, and an identical replay never bumps the
        // revision nor stacks a duplicate row.
        Entry booked = entry("raster-pdf");
        when(jdbc.query(contains("SELECT"), any(MapSqlParameterSource.class),
                any(org.springframework.jdbc.core.RowMapper.class)))
                .thenReturn(List.of(booked));
        assertFalse(underTest.upsertIfChanged(entry("raster-pdf")));
        verify(jdbc, never()).update(contains("INSERT"), any(MapSqlParameterSource.class));
        verify(jdbc, never()).update(contains("UPDATE"), any(MapSqlParameterSource.class));
    }

    @Test
    void provenanceCorrectionAloneCountsAsRealChange() {
        // A stored row that mislabeled the material (native-text) meets the
        // corrected raster-pdf booking of the same generation with identical
        // numbers: the fix lands through the update door instead of being
        // swallowed as a replay.
        Entry stale = entry(ExtractFidelityLedger.SOURCE_NATIVE_TEXT);
        when(jdbc.query(contains("SELECT"), any(MapSqlParameterSource.class),
                any(org.springframework.jdbc.core.RowMapper.class)))
                .thenReturn(List.of(stale));
        assertTrue(underTest.upsertIfChanged(entry("raster-pdf")));
        verify(jdbc).update(contains("UPDATE tp_doc_extract_fidelity"),
                any(MapSqlParameterSource.class));
    }
}
