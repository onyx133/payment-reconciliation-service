CREATE TABLE payment_order (
    order_reference varchar(64) PRIMARY KEY,
    settlement_date date NOT NULL,
    amount_minor bigint NOT NULL CHECK (amount_minor >= 0),
    currency char(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$')
);

CREATE INDEX payment_order_settlement_date_idx ON payment_order (settlement_date);

CREATE TABLE reconciliation_run (
    id uuid PRIMARY KEY,
    settlement_date date NOT NULL,
    file_sha256 char(64) NOT NULL,
    UNIQUE (settlement_date, file_sha256)
);

CREATE TABLE reconciliation_line (
    run_id uuid NOT NULL REFERENCES reconciliation_run (id),
    line_number integer NOT NULL,
    order_reference varchar(64) NOT NULL,
    outcome varchar(32) NOT NULL,
    expected_amount_minor bigint,
    expected_currency char(3),
    settled_amount_minor bigint,
    settled_currency char(3),
    settlement_rows integer NOT NULL CHECK (settlement_rows >= 0),
    PRIMARY KEY (run_id, line_number),
    UNIQUE (run_id, order_reference)
);
