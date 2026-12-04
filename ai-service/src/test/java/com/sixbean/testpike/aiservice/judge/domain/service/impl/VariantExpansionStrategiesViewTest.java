package com.sixbean.testpike.aiservice.judge.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.judge.api.dto.VariantStrategyView;
import com.sixbean.testpike.aiservice.judge.domain.component.variant.DeterministicVariantEngine;
import com.sixbean.testpike.aiservice.judge.domain.component.variant.LlmVariantStrategyExecutor;
import com.sixbean.testpike.aiservice.judge.domain.component.variant.VariantStrategyCatalog;
import com.sixbean.testpike.aiservice.judge.domain.service.VariantExpansionService;
import com.sixbean.testpike.aiservice.judge.infrastructure.remote.JudgeCoreGateway;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Read-port contract of the variant-expansion strategy catalog: the run
 * dialog lists exactly the registered rows in catalog order (registering a
 * new catalog row must reach the page without any code change), deterministic
 * legs are always open, and model legs report the same fail-soft switch read
 * the executor gate uses, so the page never offers a strategy the submit door
 * would refuse. A switched-off leg still ships its parameter-key name so the
 * page can point at the repair entry instead of silently hiding it.
 */
class VariantExpansionStrategiesViewTest {

    private static final String SYNONYM_KEY = "ai.judge.variant.synonym-rewrite.enabled";
    private static final String LANGUAGE_KEY = "ai.judge.variant.multi-language.enabled";

    private final VariantStrategyCatalog catalog = new VariantStrategyCatalog();
    private final JudgeCoreGateway core = mock(JudgeCoreGateway.class);
    private final CoreGateway genGateway = mock(CoreGateway.class);
    private final VariantExpansionService service = new VariantExpansionServiceImpl(
            catalog,
            new DeterministicVariantEngine(catalog),
            mock(LlmVariantStrategyExecutor.class),
            core,
            genGateway,
            mock(TaskProcessEventStore.class));

    private VariantStrategyView row(String code) {
        return service.strategies().stream()
                .filter(v -> v.code().equals(code))
                .findFirst()
                .orElseThrow(() -> new AssertionError("catalog row missing: " + code));
    }

    @Test
    void viewCoversEveryRegisteredRowInCatalogOrder() {
        List<VariantStrategyView> rows = service.strategies();

        assertEquals(catalog.strategies().size(), rows.size(),
                "the read port must expose every registered strategy, nothing invented");
        for (int i = 0; i < rows.size(); i++) {
            assertEquals(catalog.strategies().get(i).code(), rows.get(i).code());
            assertFalse(rows.get(i).description().isBlank(),
                    "every row carries the description shown next to the checkbox");
        }
    }

    @Test
    void deterministicLegsAreAlwaysOpenAndCarryNoSwitchKey() {
        VariantStrategyView caseVariant = row("case-variant");

        assertTrue(caseVariant.enabled(),
                "a deterministic strategy cannot be switched off");
        assertNull(caseVariant.enabledKey(),
                "only model legs name a switch key; a deterministic row must not");
    }

    @Test
    void modelLegReportsOffWithItsLiteralSwitchKey() {
        when(genGateway.getSysConfig(eq(SYNONYM_KEY))).thenReturn("false");

        VariantStrategyView synonym = row("synonym-rewrite");

        assertFalse(synonym.enabled());
        assertEquals(SYNONYM_KEY, synonym.enabledKey(),
                "the refusal hint needs the literal parameter name on screen");
    }

    @Test
    void missingOrIllegalToggleStaysOnTheShippedDefault() {
        when(genGateway.getSysConfig(eq(SYNONYM_KEY))).thenReturn(null);
        when(genGateway.getSysConfig(eq(LANGUAGE_KEY))).thenReturn("maybe");

        assertTrue(row("synonym-rewrite").enabled(),
                "an unset switch follows the shipped default (enabled), matching the executor gate");
        assertTrue(row("multi-language").enabled(),
                "an illegal value must not fork from the executor read: fail soft open");
    }
}
