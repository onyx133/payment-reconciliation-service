package io.github.onyx133.reconciliation.application;

import io.github.onyx133.reconciliation.application.ReconciliationService.Report;
import io.github.onyx133.reconciliation.domain.Reconciler.Line;
import io.github.onyx133.reconciliation.domain.Reconciler.Order;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReconciliationStore {
    boolean claim(UUID id, LocalDate date, String hash);

    List<Order> ordersOn(LocalDate date);

    void saveLines(UUID id, List<Line> lines);

    Optional<Report> findByFile(LocalDate date, String hash);

    Optional<Report> find(UUID id);
}
