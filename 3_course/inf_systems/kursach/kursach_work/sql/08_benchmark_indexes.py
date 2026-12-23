"""Печатает SQL для замеров индексов в одной сессии psql.

Запуск на «Гелиосе» из корня репозитория:
    python3 sql/08_benchmark_indexes.py | ssh -p 2222 USER@helios.cs.ifmo.ru \
        'psql -X -w -qAt -h pg -d studs -v ON_ERROR_STOP=1'

Для каждого кандидата выводится строка JSON. Схема создаётся из временных
таблиц и функций. Следующие запросы не обращаются к постоянным таблицам.
С флагом --compare-thresholds скрипт сравнивает все наборы, которые можно
получить пороговым отбором по замерам отдельных индексов.
"""

import argparse
import re
from pathlib import Path

SQL_DIR = Path(__file__).resolve().parent
MIN_SPEEDUP = 4
START = "date_trunc('day', now(), 'UTC') + interval '1 day 10 hours'"
END = "date_trunc('day', now(), 'UTC') + interval '15 days'"
OVERLAP = (
    "SELECT 1 FROM rental_resource rr JOIN rental r ON r.id=rr.rental_id "
    "WHERE rr.equipment_id=%2$s AND r.status IN ('confirmed','active') "
    f"AND r.starts_at < ({END}) AND r.ends_at > ({START})"
)
COVER = f"""SELECT 1 FROM availability_period WHERE offer_id=%1$s
    AND starts_at<=({START}) AND ends_at>=({END})"""

# Аргументы format() идут в порядке столбцов bench_context.
CASES = [
    ("idx_equipment_owner", "equipment (owner_id)",
     "SELECT * FROM equipment WHERE owner_id=%4$s"),
    ("idx_equipment_search", "equipment (software_environment, ram_gb) WHERE status = 'available'",
     "SELECT * FROM equipment WHERE status='available' AND ram_gb>=256 AND software_environment ILIKE '%%CUDA%%'"),
    ("idx_offer_equipment", "offer (equipment_id) WHERE publication_status = 'published'",
     "SELECT id FROM offer WHERE equipment_id=%2$s AND publication_status='published'"),
    ("idx_offer_cluster", "offer (cluster_id) WHERE publication_status = 'published'",
     "SELECT id FROM offer WHERE cluster_id=3 AND publication_status='published'"),
    ("idx_availability_offer_period", "availability_period (offer_id, starts_at, ends_at)", COVER),
    ("idx_availability_offer", "availability_period (offer_id)", COVER),
    ("idx_tariff_lookup", "tariff (offer_id, day_of_week, time_from)",
     "SELECT price_per_hour FROM tariff WHERE offer_id=%1$s AND day_of_week=3 "
     "AND time_from<=time '14:15' AND time_to>time '14:15' ORDER BY time_from LIMIT 1"),
    ("idx_rental_resource_equipment", "rental_resource (equipment_id)", OVERLAP),
    ("idx_rental_busy_period", "rental (starts_at, ends_at) WHERE status IN ('confirmed', 'active')", OVERLAP),
    ("idx_rental_tenant", "rental (tenant_id, status)",
     "SELECT count(*) FROM rental WHERE status='completed' AND tenant_id=%4$s"),
    ("idx_rental_provider", "rental (provider_id, status)",
     "SELECT count(*) FROM rental WHERE status='completed' AND provider_id=%4$s"),
    ("idx_rental_offer", "rental (offer_id)", "SELECT * FROM rental WHERE offer_id=%1$s"),
    ("idx_financial_rental", "financial_operation (rental_id)",
     "SELECT coalesce(sum(amount),0) FROM financial_operation WHERE rental_id=%3$s "
     "AND operation_type='rental_payment' AND status='done'"),
    ("idx_financial_deposit", "financial_operation (deposit_id)",
     "SELECT * FROM financial_operation WHERE deposit_id=(SELECT max(id) FROM deposit)"),
    ("idx_financial_account", "financial_operation (account_id, created_at DESC)",
     "SELECT * FROM financial_operation WHERE account_id=%4$s ORDER BY created_at DESC LIMIT 20"),
    ("idx_incident_open", "incident (rental_id) WHERE status = 'registered'",
     "SELECT 1 FROM incident WHERE rental_id=%5$s AND status='registered'"),
    ("idx_withdrawal_equipment", "withdrawal_request (equipment_id, status)",
     "SELECT EXISTS (SELECT 1 FROM withdrawal_request WHERE equipment_id=%7$s AND status='confirmed' "
     "AND withdrawal_from < (SELECT withdrawal_from + interval '2 hours' FROM withdrawal_request WHERE id=%8$s) "
     "AND coalesce(withdrawal_to,'infinity') > (SELECT withdrawal_from + interval '1 hour' "
     "FROM withdrawal_request WHERE id=%8$s))"),
    ("idx_settlement_rental", "rental_settlement (rental_id)", "SELECT * FROM rental_settlement WHERE rental_id=%6$s"),
    ("idx_inclusion_equipment", "cluster_inclusion (equipment_id, status)",
     "SELECT cluster_id FROM cluster_inclusion WHERE equipment_id=%2$s AND status='active'"),
    ("idx_inclusion_cluster_status", "cluster_inclusion (cluster_id, status)",
     "SELECT equipment_id FROM cluster_inclusion WHERE cluster_id=3 AND status='active' ORDER BY equipment_id"),
    ("idx_notification_account", "notification (account_id, created_at DESC)",
     "SELECT * FROM notification WHERE account_id=%4$s ORDER BY created_at DESC LIMIT 20"),
    ("idx_audit_object", "audit_log (object_type, object_id, created_at)",
     "SELECT * FROM audit_log WHERE object_type='rental' AND object_id=(SELECT max(id) FROM rental) "
     "ORDER BY created_at DESC"),
]

MEASUREMENT_SQL = """
CREATE TEMP TABLE bench_context AS
SELECT hot.offer_id, hot.equipment_id,
       (SELECT max(id) FROM rental WHERE status='confirmed' AND offer_id>9) AS rental_id,
       (SELECT owner_id FROM equipment GROUP BY owner_id ORDER BY count(*) DESC, owner_id LIMIT 1) AS owner_id,
       (SELECT rental_id FROM incident WHERE status='registered' ORDER BY id DESC LIMIT 1) AS incident_rental_id,
       (SELECT rental_id FROM rental_settlement ORDER BY id DESC LIMIT 1) AS settlement_rental_id,
       w.equipment_id AS withdrawal_equipment_id, w.id AS withdrawal_id
FROM (
    SELECT r.offer_id, rr.equipment_id
    FROM rental_resource rr JOIN rental r ON r.id=rr.rental_id JOIN offer o ON o.id=r.offer_id
    WHERE o.equipment_id=rr.equipment_id AND o.id>9
    GROUP BY r.offer_id, rr.equipment_id ORDER BY count(*) DESC, r.offer_id LIMIT 1
) hot
CROSS JOIN (SELECT id,equipment_id FROM withdrawal_request WHERE status='confirmed' ORDER BY id DESC LIMIT 1) w;

CREATE FUNCTION pg_temp.bench_ms(query text) RETURNS numeric LANGUAGE plpgsql AS $measure$
DECLARE
    plan jsonb;
    samples numeric[] := '{}';
BEGIN
    FOR run IN 1..21 LOOP
        EXECUTE 'EXPLAIN (ANALYZE, TIMING OFF, FORMAT JSON) ' || query INTO plan;
        IF run > 4 THEN
            samples := array_append(samples, (plan->0->>'Execution Time')::numeric);
        END IF;
    END LOOP;
    RETURN (SELECT percentile_disc(0.5) WITHIN GROUP (ORDER BY ms) FROM unnest(samples) AS t(ms));
END;
$measure$;

CREATE FUNCTION pg_temp.bench_compare(name text, definition text, query text)
RETURNS TABLE (without_ms numeric, with_ms numeric) LANGUAGE plpgsql AS $measure$
BEGIN
    without_ms := pg_temp.bench_ms(query);
    EXECUTE format('CREATE INDEX %I ON %s', name, definition);
    with_ms := pg_temp.bench_ms(query);
    EXECUTE format('DROP INDEX pg_temp.%I', name);
    RETURN NEXT;
END;
$measure$;

CREATE FUNCTION pg_temp.bench_book(offer_id bigint, starts_at timestamptz) RETURNS numeric
LANGUAGE plpgsql AS $measure$
DECLARE
    rental_id bigint;
    started timestamptz;
    elapsed numeric;
    samples numeric[] := '{}';
BEGIN
    FOR run IN 1..25 LOOP
        rental_id := NULL;
        BEGIN
            started := clock_timestamp();
            CALL pg_temp.uc_rent_compute(offer_id, 1, starts_at, starts_at + interval '6 hours', rental_id);
            elapsed := extract(epoch FROM clock_timestamp() - started) * 1000;
            RAISE SQLSTATE 'P0004';
        EXCEPTION WHEN SQLSTATE 'P0004' THEN
            IF run > 5 THEN samples := array_append(samples, elapsed); END IF;
        END;
    END LOOP;
    RETURN (SELECT percentile_cont(0.5) WITHIN GROUP (ORDER BY ms) FROM unnest(samples) AS t(ms));
END;
$measure$;
"""


def literal(text):
    return "'" + text.replace("'", "''") + "'"


def compare_thresholds():
    print(f"""
CREATE TEMP TABLE bench_ranked AS
SELECT name, definition,
       CASE WHEN with_ms = 0 THEN 'Infinity'::numeric
            ELSE without_ms / with_ms END AS speedup
FROM bench_results;

-- Между соседними коэффициентами набор индексов остаётся тем же.
CREATE TEMP TABLE bench_thresholds AS
SELECT speedup AS upper_limit,
       lead(speedup, 1, 0::numeric) OVER (ORDER BY speedup DESC) AS lower_limit,
       sum(count(*)) OVER (ORDER BY speedup DESC)::integer AS index_count
FROM bench_ranked GROUP BY speedup;
INSERT INTO bench_thresholds VALUES (NULL, NULL, 0);

CREATE TEMP TABLE bench_rounds (round integer, index_count integer, ms numeric);
DO $compare_thresholds$
DECLARE
    variant record;
    candidate record;
    elapsed numeric;
BEGIN
    FOR variant IN
        SELECT round, index_count, upper_limit
        FROM generate_series(1, 5) AS round CROSS JOIN bench_thresholds
        ORDER BY round, md5(round::text || ':' || index_count::text)
    LOOP
        BEGIN
            FOR candidate IN
                SELECT name, definition FROM bench_ranked
                WHERE speedup >= variant.upper_limit ORDER BY name
            LOOP
                EXECUTE format('CREATE INDEX %I ON %s', candidate.name, candidate.definition);
            END LOOP;
            SELECT pg_temp.bench_book(offer_id, {START}) INTO STRICT elapsed FROM bench_context;
            RAISE SQLSTATE 'PZ001';  -- Откатывает индексы текущего набора.
        EXCEPTION WHEN SQLSTATE 'PZ001' THEN
            INSERT INTO bench_rounds VALUES (variant.round, variant.index_count, elapsed);
        END;
    END LOOP;
END;
$compare_thresholds$;

SELECT jsonb_build_object('type', 'threshold', 'index_count', t.index_count,
           'lower_exclusive', t.lower_limit, 'upper_inclusive', t.upper_limit,
           'median_ms', percentile_disc(0.5) WITHIN GROUP (ORDER BY r.ms),
           'round_ms', jsonb_agg(r.ms ORDER BY r.round),
           'indexes', ARRAY(SELECT name FROM bench_ranked WHERE speedup >= t.upper_limit ORDER BY name))
FROM bench_thresholds t JOIN bench_rounds r USING (index_count)
GROUP BY t.index_count, t.lower_limit, t.upper_limit
ORDER BY t.index_count;
""")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--compare-thresholds", action="store_true")
    args = parser.parse_args()
    tables = (SQL_DIR / "01_create_tables.sql").read_text()
    triggers = (SQL_DIR / "02_triggers.sql").read_text()
    procedures = (SQL_DIR / "03_functions.sql").read_text()
    seed = (SQL_DIR / "05_seed.sql").read_text()
    names = re.findall(r"^CREATE (?:OR REPLACE )?(?:FUNCTION|PROCEDURE) (\w+)\(", triggers + procedures, re.M)
    routines = re.compile(r"\b(" + "|".join(map(re.escape, names)) + r")\(")

    print(r"\set ON_ERROR_STOP on")
    print("SET search_path TO pg_temp, pg_catalog; SET statement_timeout TO '5min';")
    print("SET temp_buffers TO '64MB'; BEGIN;")
    print(re.sub(r"^CREATE TABLE ", "CREATE TEMP TABLE ", tables, flags=re.M))
    print(routines.sub(r"pg_temp.\1(", triggers + "\n" + procedures + "\n" + seed))
    print("COMMIT;")
    print(
        "VACUUM (ANALYZE) rental, rental_resource, availability_period, offer, tariff, "
        "financial_operation, deposit, equipment, cluster_inclusion, incident, "
        "withdrawal_request, rental_settlement, notification, audit_log;"
    )
    print("BEGIN;")
    print(MEASUREMENT_SQL)
    print("CREATE TEMP TABLE bench_cases (id integer, name text, definition text, query text);")
    values = ",\n".join(
        f"({i}, {literal(name)}, {literal(definition)}, {literal(query)})"
        for i, (name, definition, query) in enumerate(CASES, 1)
    )
    print("INSERT INTO bench_cases VALUES\n" + values + ";")
    print(f"""
CREATE TEMP TABLE bench_results AS
SELECT c.id, c.name, c.definition, t.without_ms, t.with_ms,
       t.without_ms >= {MIN_SPEEDUP} * t.with_ms AS selected
FROM bench_cases c CROSS JOIN bench_context x
CROSS JOIN LATERAL pg_temp.bench_compare(c.name, c.definition,
    format(c.query, x.offer_id, x.equipment_id, x.rental_id, x.owner_id, x.incident_rental_id,
           x.settlement_rental_id, x.withdrawal_equipment_id, x.withdrawal_id)) t
ORDER BY c.id;
SELECT jsonb_build_object('type','environment', 'database',current_database(),
                          'server_version',current_setting('server_version'),
                          'rentals',(SELECT count(*) FROM rental));
SELECT to_jsonb(r) AS result FROM bench_results r ORDER BY id;
""")
    if args.compare_thresholds:
        compare_thresholds()
        print("ROLLBACK;")
        return
    print(f"CREATE TEMP TABLE bench_total AS SELECT pg_temp.bench_book(offer_id, {START}) AS without_ms FROM bench_context;")
    print("""
DO $create_indexes$
DECLARE r record;
BEGIN
    FOR r IN SELECT name, definition FROM bench_results WHERE selected ORDER BY id LOOP
        EXECUTE format('CREATE INDEX %I ON %s', r.name, r.definition);
    END LOOP;
END;
$create_indexes$;
""")
    print(f"""SELECT jsonb_build_object('type','summary','without_ms',b.without_ms,
       'with_ms',pg_temp.bench_book(x.offer_id, {START}),
       'selected',(SELECT count(*) FROM bench_results WHERE selected)) FROM bench_context x CROSS JOIN bench_total b;""")
    print("ROLLBACK;")


if __name__ == "__main__":
    main()
