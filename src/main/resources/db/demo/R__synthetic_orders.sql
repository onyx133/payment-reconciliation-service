INSERT INTO payment_order (order_reference, settlement_date, amount_minor, currency) VALUES
    ('ORD-100', '2026-04-30', 12500, 'USD'),
    ('ORD-200', '2026-04-30', 3200, 'USD'),
    ('ORD-300', '2026-04-30', 9900, 'USD'),
    ('ORD-400', '2026-04-30', 700, 'USD'),
    ('ORD-500', '2026-04-30', 2500, 'USD')
ON CONFLICT (order_reference) DO NOTHING;
