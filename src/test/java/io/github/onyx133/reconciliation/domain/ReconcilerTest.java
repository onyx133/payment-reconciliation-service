package io.github.onyx133.reconciliation.domain;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.onyx133.reconciliation.domain.Reconciler.Order;
import io.github.onyx133.reconciliation.domain.Reconciler.Outcome;
import io.github.onyx133.reconciliation.domain.Reconciler.Settlement;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReconcilerTest {
    @Test
    void givesOneOrderedResultPerReference() {
        var orders = List.of(order("D", 1900), order("C", 99), order("B", 200), order("A", 400));
        var settlements = List.of(settlement("E", 33), settlement("B", 100), settlement("A", 400),
                settlement("D", 1900), settlement("D", 1800));

        var lines = Reconciler.reconcile(orders, settlements);

        assertThat(lines).extracting(Reconciler.Line::orderReference).containsExactly("A", "B", "C", "D", "E");
        assertThat(lines).extracting(Reconciler.Line::outcome).containsExactly(
                Outcome.MATCHED, Outcome.AMOUNT_MISMATCH, Outcome.MISSING_SETTLEMENT,
                Outcome.DUPLICATE_SETTLEMENT, Outcome.ORPHAN_SETTLEMENT);
        assertThat(lines.get(1).expectedAmountMinor()).isEqualTo(200L);
        assertThat(lines.get(1).settledAmountMinor()).isEqualTo(100L);
        assertThat(lines.get(3).settlementRows()).isEqualTo(2);
        assertThat(lines.get(3).settledAmountMinor()).isNull();
    }

    @Test
    void checksCurrencyBeforeComparingAmounts() {
        var lines = Reconciler.reconcile(List.of(order("A", 99)), List.of(new Settlement("A", 88, "EUR")));

        assertThat(lines.getFirst().outcome()).isEqualTo(Outcome.CURRENCY_MISMATCH);
        assertThat(lines.getFirst().expectedCurrency()).isEqualTo("USD");
        assertThat(lines.getFirst().settledCurrency()).isEqualTo("EUR");
    }

    @Test
    void flagsDuplicateReferencesWithoutAnOrder() {
        var lines = Reconciler.reconcile(List.of(), List.of(settlement("A", 10), settlement("A", 10)));

        assertThat(lines.getFirst().outcome()).isEqualTo(Outcome.DUPLICATE_SETTLEMENT);
        assertThat(lines.getFirst().expectedAmountMinor()).isNull();
    }

    @Test
    void handlesAnEmptyStatementAndOrderSet() {
        assertThat(Reconciler.reconcile(List.of(), List.of())).isEmpty();
    }

    private Order order(String reference, long amount) {
        return new Order(reference, amount, "USD");
    }

    private Settlement settlement(String reference, long amount) {
        return new Settlement(reference, amount, "USD");
    }
}
