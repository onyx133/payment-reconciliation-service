# Payment Reconciliation Service

[![Verify](https://github.com/onyx133/payment-reconciliation-service/actions/workflows/verify.yml/badge.svg)](https://github.com/onyx133/payment-reconciliation-service/actions/workflows/verify.yml)

A Java 21 and Spring Boot service that compares a settlement CSV with orders expected to settle on a given date. It produces an immutable report and returns the same report when the same file is submitted again. Five synthetic orders exercise all six outcomes.

## Run the demo

Start the API and its PostgreSQL database with Docker Compose. The API listens on `127.0.0.1:8080` on the host.

```bash
docker compose up --build -d
curl --fail-with-body --retry 15 --retry-all-errors --retry-delay 2 -i \
  -H 'Content-Type: text/csv' \
  --data-binary '@demo/settlement.csv' \
  'http://127.0.0.1:8080/reconciliations?settlementDate=2026-04-30'
```

In PowerShell, use `curl.exe` and run the upload on one line.

```powershell
curl.exe --fail-with-body --retry 15 --retry-all-errors --retry-delay 2 -i -H 'Content-Type: text/csv' --data-binary '@demo/settlement.csv' 'http://127.0.0.1:8080/reconciliations?settlementDate=2026-04-30'
```

The first upload returns **201 Created** and a `Location` header. Repeat the upload to receive **200 OK** with the same report ID and lines. A report can be retrieved with `GET /reconciliations/{id}`.

| Order | Outcome | What the sample shows |
| --- | --- | --- |
| ORD-100 | `MATCHED` | Amount and currency agree |
| ORD-200 | `AMOUNT_MISMATCH` | Expected 3,200 and settled 3,000 USD minor units |
| ORD-300 | `MISSING_SETTLEMENT` | An expected order has no settlement row |
| ORD-400 | `DUPLICATE_SETTLEMENT` | Two rows share a reference and require review |
| ORD-500 | `CURRENCY_MISMATCH` | Expected USD and received EUR |
| ORD-999 | `ORPHAN_SETTLEMENT` | A settlement references an order missing from this date |

`docker compose down` stops the demo and retains its reports. For a fresh synthetic database, `docker compose down --volumes` removes the demo volume.

## API and matching rules

Upload raw UTF-8 CSV with `Content-Type: text/csv` and the query parameter `settlementDate=YYYY-MM-DD`. Use the exact header `order_reference,amount_minor,currency`. Amounts are nonnegative 64-bit integers in minor units and currency codes use three uppercase ASCII letters. Files can contain up to 1,000 data records and 256 KiB. Invalid input returns **400** and oversized input returns **413**.

Reports contain one line per reference sorted by reference. Duplicate rows take precedence and both their count and expected order details are kept for review. A single row is compared by currency before amount. The order cohort comes from `payment_order.settlement_date`. A header-only file reports the day's orders as missing settlements.

The demo operates on one expected settlement per order and one report per submitted statement. The report keeps the result of comparing against the orders visible at the time of the run.

## Design

```mermaid
flowchart LR
    CSV[Settlement CSV] --> HTTP[Spring MVC and CSV parsing]
    HTTP --> Service[Transactional application service]
    Service --> Rules[Pure Java matching rules]
    Service --> Port[Persistence interface]
    Adapter[PostgreSQL adapter] -. implements .-> Port
    Adapter --> DB[(PostgreSQL)]
```

PostgreSQL enforces a unique key on **settlement date and SHA-256 of the uploaded bytes**. The service claims that key and stores report lines in the same transaction. A concurrent upload waits on the unique key, then reads the committed report. A failed write rolls back the claim, so a retry can create the report. The identity is based on exact bytes, which means a change in row order or line endings creates a new report while the matching result stays deterministic.

## Tests

Run the Java unit tests with `./mvnw test`, or `.\mvnw.cmd test` on Windows. They cover the matching rules, CSV parsing and validation.

Run the HTTP and PostgreSQL integration tests with `./mvnw verify -Ppostgres-it`. Set `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD` for a test PostgreSQL database whose user can create schemas. Tests use a generated isolated schema, an actual HTTP listener and eight simultaneous requests to test concurrent submissions. GitHub Actions runs these tests and checks the Docker Compose demo separately.
