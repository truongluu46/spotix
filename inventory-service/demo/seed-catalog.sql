-- Optional local demo data. Run after Flyway has created the tables.
BEGIN;

INSERT INTO events(id, title, description, venue)
VALUES ('d32f0000-0000-4000-8000-000000000001', 'Spotix Demo Concert',
        'Local demo catalog with 100 seats', 'Spotix Demo Hall')
ON CONFLICT (id) DO NOTHING;

INSERT INTO shows(id, event_id, starts_at, sale_opens_at, sale_closes_at, status)
SELECT 'd32f0000-0000-4000-8000-000000000002', id, now() + interval '30 days',
       now() - interval '1 minute', now() + interval '29 days', 'PUBLISHED'
FROM events
WHERE id = 'd32f0000-0000-4000-8000-000000000001'
ON CONFLICT (id) DO NOTHING;

INSERT INTO show_seats(id, show_id, seat_code, price)
SELECT gen_random_uuid(), 'd32f0000-0000-4000-8000-000000000002', 'A' || number, 150000
FROM generate_series(1, 100) AS seats(number)
ON CONFLICT (show_id, seat_code) DO NOTHING;

COMMIT;
