package io.github.onyx133.reconciliation.application;

import io.github.onyx133.reconciliation.domain.Reconciler;
import io.github.onyx133.reconciliation.domain.Reconciler.Line;
import io.github.onyx133.reconciliation.domain.Reconciler.Settlement;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReconciliationService {
    private final ReconciliationStore store;

    public ReconciliationService(ReconciliationStore store) {
        this.store = store;
    }

    public record Report(UUID id, LocalDate settlementDate, List<Line> lines) {}

    public record Submission(Report report, boolean created) {}

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Submission submit(LocalDate date, String hash, List<Settlement> settlements) {
        UUID id = UUID.randomUUID();
        if (!store.claim(id, date, hash)) {
            // The INSERT waits for the winning transaction. This SELECT gets a fresh snapshot.
            return new Submission(store.findByFile(date, hash).orElseThrow(), false);
        }
        List<Line> lines = Reconciler.reconcile(store.ordersOn(date), settlements);
        store.saveLines(id, lines);
        return new Submission(new Report(id, date, lines), true);
    }

    @Transactional(readOnly = true)
    public Optional<Report> find(UUID id) {
        return store.find(id);
    }
}
