package io.github.onyx133.reconciliation.persistence;

import io.github.onyx133.reconciliation.application.ReconciliationService.Report;
import io.github.onyx133.reconciliation.application.ReconciliationStore;
import io.github.onyx133.reconciliation.domain.Reconciler.Line;
import io.github.onyx133.reconciliation.domain.Reconciler.Order;
import io.github.onyx133.reconciliation.domain.Reconciler.Outcome;
import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PostgresReconciliations implements ReconciliationStore {
    private final JdbcTemplate jdbc;
    private final JdbcClient queries;

    public PostgresReconciliations(JdbcTemplate jdbc, JdbcClient queries) {
        this.jdbc = jdbc;
        this.queries = queries;
    }

    @Override
    public boolean claim(UUID id, LocalDate date, String hash) {
        return queries.sql("""
                INSERT INTO reconciliation_run (id, settlement_date, file_sha256)
                VALUES (:id, :date, :hash)
                ON CONFLICT (settlement_date, file_sha256) DO NOTHING
                """).param("id", id).param("date", date).param("hash", hash).update() == 1;
    }

    @Override
    public List<Order> ordersOn(LocalDate date) {
        return queries.sql("""
                SELECT order_reference, amount_minor, currency
                FROM payment_order WHERE settlement_date = :date
                """).param("date", date)
                .query((row, number) -> new Order(row.getString("order_reference"),
                        row.getLong("amount_minor"), row.getString("currency"))).list();
    }

    @Override
    public void saveLines(UUID id, List<Line> lines) {
        if (lines.isEmpty()) {
            return;
        }
        var arguments = IntStream.range(0, lines.size()).mapToObj(index -> {
            Line line = lines.get(index);
            return new Object[]{id, index + 1, line.orderReference(), line.outcome().name(),
                    line.expectedAmountMinor(), line.expectedCurrency(), line.settledAmountMinor(),
                    line.settledCurrency(), line.settlementRows()};
        }).toList();
        jdbc.batchUpdate("""
                INSERT INTO reconciliation_line (
                    run_id, line_number, order_reference, outcome, expected_amount_minor,
                    expected_currency, settled_amount_minor, settled_currency, settlement_rows
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, arguments, new int[]{Types.OTHER, Types.INTEGER, Types.VARCHAR, Types.VARCHAR,
                Types.BIGINT, Types.CHAR, Types.BIGINT, Types.CHAR, Types.INTEGER});
    }

    @Override
    public Optional<Report> findByFile(LocalDate date, String hash) {
        return queries.sql("""
                SELECT id FROM reconciliation_run
                WHERE settlement_date = :date AND file_sha256 = :hash
                """).param("date", date).param("hash", hash)
                .query(UUID.class).optional().map(id -> new Report(id, date, linesFor(id)));
    }

    @Override
    public Optional<Report> find(UUID id) {
        return queries.sql("SELECT settlement_date FROM reconciliation_run WHERE id = :id")
                .param("id", id).query(LocalDate.class).optional()
                .map(date -> new Report(id, date, linesFor(id)));
    }

    private List<Line> linesFor(UUID id) {
        return queries.sql("""
                SELECT order_reference, outcome, expected_amount_minor, expected_currency,
                       settled_amount_minor, settled_currency, settlement_rows
                FROM reconciliation_line WHERE run_id = :id ORDER BY line_number
                """).param("id", id).query((row, number) -> new Line(
                row.getString("order_reference"), Outcome.valueOf(row.getString("outcome")),
                row.getObject("expected_amount_minor", Long.class), row.getString("expected_currency"),
                row.getObject("settled_amount_minor", Long.class), row.getString("settled_currency"),
                row.getInt("settlement_rows")
        )).list();
    }
}
