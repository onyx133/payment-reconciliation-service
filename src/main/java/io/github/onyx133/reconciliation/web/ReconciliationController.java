package io.github.onyx133.reconciliation.web;

import io.github.onyx133.reconciliation.application.ReconciliationService;
import io.github.onyx133.reconciliation.application.ReconciliationService.Report;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/reconciliations")
public class ReconciliationController {
    private final ReconciliationService service;

    public ReconciliationController(ReconciliationService service) {
        this.service = service;
    }

    @PostMapping(consumes = "text/csv")
    public ResponseEntity<Report> submit(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate settlementDate,
            HttpServletRequest request
    ) throws IOException {
        byte[] body = request.getInputStream().readNBytes(SettlementCsv.MAX_FILE_BYTES + 1);
        if (body.length > SettlementCsv.MAX_FILE_BYTES) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "The CSV limit is 256 KiB.");
        }
        var submission = service.submit(settlementDate, sha256(body), SettlementCsv.parse(body));
        Report report = submission.report();
        return submission.created()
                ? ResponseEntity.created(URI.create("/reconciliations/" + report.id())).body(report)
                : ResponseEntity.ok(report);
    }

    @GetMapping("/{id}")
    public Report find(@PathVariable UUID id) {
        return service.find(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Reconciliation report not found."));
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Java's required SHA-256 implementation is unavailable.", e);
        }
    }
}
