package io.github.onyx133.reconciliation.domain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Collectors;

public final class Reconciler {
    private Reconciler() {}

    public record Order(String reference, long amountMinor, String currency) {}

    public record Settlement(String reference, long amountMinor, String currency) {}

    public enum Outcome {
        MATCHED,
        AMOUNT_MISMATCH,
        CURRENCY_MISMATCH,
        MISSING_SETTLEMENT,
        ORPHAN_SETTLEMENT,
        DUPLICATE_SETTLEMENT
    }

    public record Line(
            String orderReference,
            Outcome outcome,
            Long expectedAmountMinor,
            String expectedCurrency,
            Long settledAmountMinor,
            String settledCurrency,
            int settlementRows
    ) {}

    public static List<Line> reconcile(Collection<Order> orders, Collection<Settlement> settlements) {
        Map<String, Order> ordersByReference = orders.stream()
                .collect(Collectors.toMap(Order::reference, order -> order));
        Map<String, List<Settlement>> settlementsByReference = settlements.stream()
                .collect(Collectors.groupingBy(Settlement::reference));

        SortedSet<String> references = new TreeSet<>(ordersByReference.keySet());
        references.addAll(settlementsByReference.keySet());

        List<Line> lines = new ArrayList<>(references.size());
        for (String reference : references) {
            Order order = ordersByReference.get(reference);
            List<Settlement> rows = settlementsByReference.getOrDefault(reference, List.of());
            Settlement settlement = rows.size() == 1 ? rows.getFirst() : null;
            lines.add(new Line(
                    reference, outcome(order, settlement, rows.size()),
                    order == null ? null : order.amountMinor(),
                    order == null ? null : order.currency(),
                    settlement == null ? null : settlement.amountMinor(),
                    settlement == null ? null : settlement.currency(),
                    rows.size()
            ));
        }
        return List.copyOf(lines);
    }

    private static Outcome outcome(Order order, Settlement settlement, int settlementRows) {
        if (settlementRows > 1) {
            return Outcome.DUPLICATE_SETTLEMENT;
        }
        if (order == null) {
            return Outcome.ORPHAN_SETTLEMENT;
        }
        if (settlement == null) {
            return Outcome.MISSING_SETTLEMENT;
        }
        if (!order.currency().equals(settlement.currency())) {
            return Outcome.CURRENCY_MISMATCH;
        }
        return order.amountMinor() == settlement.amountMinor() ? Outcome.MATCHED : Outcome.AMOUNT_MISMATCH;
    }
}
