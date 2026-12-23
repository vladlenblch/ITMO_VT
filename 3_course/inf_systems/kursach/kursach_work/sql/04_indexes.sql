-- Индексы, ускорившие проверяемый запрос хотя бы в 4 раза.
-- Порог дал минимальное время оформления аренды среди проверенных наборов.
-- Замеры в studs на helios.cs.ifmo.ru (PostgreSQL 18.3).
-- Воспроизведение замеров: sql/08_benchmark_indexes.py --compare-thresholds.

-- 0.327 -> 0.029 мс, ускорение 11.3 раза.
CREATE INDEX idx_equipment_owner
    ON equipment (owner_id);

-- 0.373 -> 0.013 мс, ускорение 28.7 раза.
CREATE INDEX idx_offer_equipment
    ON offer (equipment_id) WHERE publication_status = 'published';

-- 0.364 -> 0.013 мс, ускорение 28.0 раза.
CREATE INDEX idx_offer_cluster
    ON offer (cluster_id) WHERE publication_status = 'published';

-- 0.962 -> 0.024 мс, ускорение 40.1 раза.
CREATE INDEX idx_availability_offer_period
    ON availability_period (offer_id, starts_at, ends_at);

-- 0.957 -> 0.031 мс, ускорение 30.9 раза.
CREATE INDEX idx_availability_offer
    ON availability_period (offer_id);

-- 7.636 -> 0.028 мс, ускорение 272.7 раза.
CREATE INDEX idx_tariff_lookup
    ON tariff (offer_id, day_of_week, time_from);

-- 3.178 -> 0.374 мс, ускорение 8.5 раза.
CREATE INDEX idx_rental_resource_equipment
    ON rental_resource (equipment_id);

-- 6.488 -> 0.026 мс, ускорение 249.5 раза.
CREATE INDEX idx_rental_tenant
    ON rental (tenant_id, status);

-- 6.454 -> 0.033 мс, ускорение 195.6 раза.
CREATE INDEX idx_rental_provider
    ON rental (provider_id, status);

-- 3.642 -> 0.074 мс, ускорение 49.2 раза.
CREATE INDEX idx_rental_offer
    ON rental (offer_id);

-- 15.899 -> 0.024 мс, ускорение 662.5 раза.
CREATE INDEX idx_financial_rental
    ON financial_operation (rental_id);

-- 13.019 -> 0.032 мс, ускорение 406.8 раза.
CREATE INDEX idx_financial_deposit
    ON financial_operation (deposit_id);

-- 11.770 -> 0.026 мс, ускорение 452.7 раза.
CREATE INDEX idx_financial_account
    ON financial_operation (account_id, created_at DESC);

-- 0.218 -> 0.013 мс, ускорение 16.8 раза.
CREATE INDEX idx_incident_open
    ON incident (rental_id) WHERE status = 'registered';

-- 0.170 -> 0.031 мс, ускорение 5.5 раза.
CREATE INDEX idx_withdrawal_equipment
    ON withdrawal_request (equipment_id, status);

-- 0.056 -> 0.013 мс, ускорение 4.3 раза.
CREATE INDEX idx_settlement_rental
    ON rental_settlement (rental_id);

-- 2.483 -> 0.021 мс, ускорение 118.2 раза.
CREATE INDEX idx_notification_account
    ON notification (account_id, created_at DESC);

-- 5.111 -> 0.033 мс, ускорение 154.9 раза.
CREATE INDEX idx_audit_object
    ON audit_log (object_type, object_id, created_at);
