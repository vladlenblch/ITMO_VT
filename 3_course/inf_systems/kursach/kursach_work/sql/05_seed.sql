-- Тестовые данные. Вместо паролей используются заглушки.
-- Данные охватывают все прецеденты: аренды в разных состояниях, залоги,
-- страхование, платежи, инцидент, кластеры (активный и предлагаемый).

-- Участники: 1 alice, 2 bob, 3 carol, 4 dave, 5 erin (новая учетная запись), 6 frank.
INSERT INTO account (login, password_hash, trust_score, violation_count, created_at) VALUES
    ('alice', '$2a$10$stubstubstubstubstubstuOQ1aliceHashStubStubStubStubStub0', 80, 0, now() - interval '400 days'),
    ('bob',   '$2a$10$stubstubstubstubstubstuOQ1bobHashStubStubStubStubStubSt0', 70, 0, now() - interval '300 days'),
    ('carol', '$2a$10$stubstubstubstubstubstuOQ1carolHashStubStubStubStubStub0', 60, 1, now() - interval '200 days'),
    ('dave',  '$2a$10$stubstubstubstubstubstuOQ1daveHashStubStubStubStubStubS0', 25, 0, now() - interval '100 days'),
    ('erin',  '$2a$10$stubstubstubstubstubstuOQ1erinHashStubStubStubStubStubS0', 50, 0, now()),
    ('frank', '$2a$10$stubstubstubstubstubstuOQ1frankHashStubStubStubStubStub0', 55, 0, now() - interval '90 days');

-- Оборудование: 1-2 alice, 3-4 bob, 5-6 dave, 7 frank (недоступно), 8 carol.
INSERT INTO equipment (owner_id, cpu, ram_gb, gpu, video_memory_gb, storage_gb, network_mbps, software_environment, status) VALUES
    (1, 'AMD EPYC 7543',        256, 'NVIDIA A100',    40, 4000, 10000, 'Ubuntu 22.04, CUDA 12, PyTorch', 'available'),
    (1, 'Intel Xeon 6248',      128, 'NVIDIA V100',    32, 2000, 10000, 'Ubuntu 20.04, CUDA 11',          'available'),
    (2, 'AMD Ryzen 9 7950X',     64, 'NVIDIA RTX 4090', 24, 2000, 1000,  'Windows 11, CUDA 12',            'available'),
    (2, 'Intel Core i9-13900K',  64, NULL,              NULL, 1000, 1000, 'Ubuntu 22.04',                  'available'),
    (4, 'AMD EPYC 7763',        512, NULL,              NULL, 8000, 25000, 'Debian 12, Docker',            'available'),
    (4, 'Intel Xeon 8358',      256, 'NVIDIA A40',     48, 4000, 25000, 'Debian 12, CUDA 12',             'available'),
    (6, 'AMD Ryzen 7 5800X',     32, 'NVIDIA RTX 3070',  8, 1000, 1000,  'Ubuntu 22.04',                  'unavailable'),
    (3, 'Intel Core i7-12700',   32, NULL,              NULL,  500, 1000, 'Ubuntu 22.04',                  'available');

-- Кластер 1 (инициатор bob): активный, три узла трех владельцев.
-- Кластер 2 (инициатор alice): предлагаемый, bob еще не подтвердил участие.
INSERT INTO cluster (initiator_id, status, responsibility_terms, income_distribution_terms) VALUES
    (2, 'proposed', 'Каждый владелец отвечает за доступность своих узлов', 'Доход делится по долям узлов'),
    (1, 'proposed', 'Каждый владелец отвечает за доступность своих узлов', 'Доход делится по долям узлов');

INSERT INTO cluster_inclusion (cluster_id, equipment_id, income_share, available_from, available_to)
SELECT c, e, share, date_trunc('day', now(), 'UTC') +
       CASE WHEN c = 1 THEN interval '-30 days' ELSE interval '9 days' END,
       date_trunc('day', now(), 'UTC') + interval '1 year'
FROM (VALUES (1, 3, 40), (1, 5, 35), (1, 2, 25), (2, 1, 60), (2, 4, 40)) AS n(c, e, share);

-- Согласие владельцев: по кластеру 1 все, по кластеру 2 только alice.
INSERT INTO inclusion_consent (inclusion_id, account_id)
SELECT i.id, e.owner_id
FROM cluster_inclusion i JOIN equipment e ON e.id = i.equipment_id
WHERE i.cluster_id = 1 OR (i.cluster_id = 2 AND e.owner_id = 1);

UPDATE cluster SET status = 'active' WHERE id = 1;
UPDATE cluster_inclusion SET status = 'active' WHERE cluster_id = 1;

-- Предложения: по одному на оборудование 1-6 и 8, предложение 7 - черновик, 9 - кластера 1.
INSERT INTO offer (equipment_id, cluster_id, timezone, publication_status, published_at) VALUES
    (1, NULL, 'Europe/Moscow',      'published', now() - interval '30 days'),
    (2, NULL, 'Europe/Moscow',      'published', now() - interval '30 days'),
    (3, NULL, 'Europe/Berlin',      'published', now() - interval '30 days'),
    (4, NULL, 'Europe/Berlin',      'published', now() - interval '30 days'),
    (5, NULL, 'Asia/Novosibirsk',   'published', now() - interval '30 days'),
    (6, NULL, 'Asia/Novosibirsk',   'published', now() - interval '30 days'),
    (7, NULL, 'Europe/Moscow',      'draft',     NULL),
    (8, NULL, 'Europe/Moscow',      'published', now() - interval '30 days'),
    (NULL, 1, 'Europe/Moscow',      'published', now() - interval '30 days');

INSERT INTO availability_period (offer_id, starts_at, ends_at)
SELECT id, date_trunc('day', now(), 'UTC') - interval '30 days',
       date_trunc('day', now(), 'UTC') + interval '1 year'
FROM offer WHERE publication_status = 'published';

-- Тарифы: днем (06:00-22:00) основная цена, вечером и ночью 60 % от нее, все дни недели.
INSERT INTO tariff (offer_id, day_of_week, time_from, time_to, price_per_hour)
SELECT p.offer_id, d.dow, w.t_from, w.t_to, round(p.price * w.k, 2)
FROM (VALUES (1, 100), (2, 70), (3, 90), (4, 30), (5, 60), (6, 120), (8, 20), (9, 250))
         AS p (offer_id, price)
CROSS JOIN generate_series(1, 7) AS d (dow)
CROSS JOIN (VALUES ('06:00'::time, '22:00'::time, 1.0),
                   ('22:00'::time, '24:00'::time, 0.6),
                   ('00:00'::time, '06:00'::time, 0.6)) AS w (t_from, t_to, k);

-- Для проверки индексов добавляем 1000 аккаунтов, 5000 единиц оборудования и 50000 аренд поверх демо-данных.
-- Номера демо-записей остаются прежними. Распределение повторяется при пересоздании базы.
INSERT INTO account (login, password_hash, trust_score, violation_count, created_at)
SELECT 'bench_' || lpad(n::text, 4, '0'), 'test-password-hash',
       round(35 + (n * 173 % 6501) / 100.0, 2),
       CASE WHEN n % 10 < 7 THEN 0 ELSE 1 + n % 5 END,
       now() - (500 + n * 43 % 1000) * interval '1 day'
FROM generate_series(1, 1000) AS g(n)
ORDER BY n;

WITH owners AS (
    SELECT id, row_number() OVER (ORDER BY id) AS num, count(*) OVER () AS total
    FROM account WHERE starts_with(login, 'bench_')
), profiles (num, cpu, ram, gpu, vram, storage, network, environment) AS (
    VALUES
        (1, 'Intel Core i5-12400',    16, NULL,              NULL,  512,  1000, 'Ubuntu 24.04'),
        (2, 'AMD Ryzen 7 7700',       32, 'NVIDIA RTX 3060', 12,   1024,  1000, 'Windows 11, CUDA 12'),
        (3, 'Intel Xeon Silver 4314', 64, NULL,              NULL, 2048,  2500, 'Debian 12, Docker'),
        (4, 'AMD EPYC 7313',         128, NULL,              NULL, 4096, 10000, 'Rocky Linux 9, Podman'),
        (5, 'AMD Ryzen 9 7950X',      96, 'NVIDIA RTX 4090', 24,   2048,  2500, 'Ubuntu 24.04, CUDA 12'),
        (6, 'AMD EPYC 7543',         256, 'NVIDIA A100',     40,   4096, 25000, 'Ubuntu 22.04, CUDA 12, PyTorch'),
        (7, 'Intel Xeon Gold 6430',  384, 'NVIDIA L40S',     48,   8192, 25000, 'Debian 12, CUDA 12'),
        (8, 'AMD EPYC 9654',         768, 'NVIDIA H100',     80,  16384, 50000, 'Rocky Linux 9, CUDA 12')
)
INSERT INTO equipment (owner_id, cpu, ram_gb, gpu, video_memory_gb, storage_gb, network_mbps,
                       software_environment, status)
SELECT o.id, p.cpu, p.ram, p.gpu, p.vram, p.storage, p.network, p.environment,
       CASE WHEN n % 13 IN (0, 1) THEN 'unavailable' ELSE 'available' END
FROM generate_series(1, 5000) AS g(n)
JOIN owners o ON o.num = 1 + (n * 37 + n / 10) %
    (CASE WHEN n % 10 < 3 THEN least(o.total, 80) ELSE o.total END)
JOIN profiles p ON p.num = least(1 + (n * 11 + n / 11) % 8, 1 + (n * 17 + n / 7) % 8)
ORDER BY n;

-- Двести кластеров по два разных узла. В каталоге будут активные, предложенные и распущенные.
WITH nodes AS (
    SELECT e.id, e.owner_id, row_number() OVER (ORDER BY e.id) AS num
    FROM equipment e JOIN account a ON a.id = e.owner_id
    WHERE starts_with(a.login, 'bench_') AND e.status = 'available'
    ORDER BY e.id LIMIT 400
), new_clusters AS (
    INSERT INTO cluster (initiator_id, responsibility_terms, income_distribution_terms)
    SELECT owner_id, 'Каждый владелец отвечает за свой узел', 'Доход по долям участников'
    FROM nodes WHERE num % 2 = 1 ORDER BY num
    RETURNING id
), numbered_clusters AS (
    SELECT id, row_number() OVER (ORDER BY id) AS num FROM new_clusters
)
INSERT INTO cluster_inclusion (cluster_id, equipment_id, income_share, available_from, available_to)
SELECT c.id, n.id, CASE WHEN n.num % 2 = 1 THEN 60 ELSE 40 END,
       date_trunc('day', now(), 'UTC') - interval '8808 hours',
       date_trunc('day', now(), 'UTC') + interval '8640 hours'
FROM nodes n JOIN numbered_clusters c ON c.num = (n.num + 1) / 2;

INSERT INTO inclusion_consent (inclusion_id, account_id)
SELECT i.id, e.owner_id
FROM cluster_inclusion i JOIN equipment e ON e.id = i.equipment_id
WHERE i.cluster_id > 2 AND (i.cluster_id % 10 < 7 OR (i.cluster_id % 10 IN (7, 8) AND i.income_share = 60));

UPDATE cluster SET status = CASE WHEN id % 10 < 7 THEN 'active' ELSE 'dissolved' END
WHERE id > 2 AND id % 10 NOT IN (7, 8);
UPDATE cluster_inclusion i SET status = CASE WHEN c.status = 'active' THEN 'active' ELSE 'rejected' END
FROM cluster c WHERE c.id = i.cluster_id AND c.id > 2 AND c.status <> 'proposed';

WITH catalog AS (
    SELECT e.id AS equipment_id, NULL::bigint AS cluster_id, e.id AS variant,
           CASE WHEN e.id % 11 = 0 THEN 'draft'
                WHEN e.status = 'unavailable' OR e.id % 17 = 0 THEN 'withdrawn'
                ELSE 'published' END AS status
    FROM equipment e JOIN account a ON a.id = e.owner_id
    WHERE starts_with(a.login, 'bench_')
    UNION ALL
    SELECT NULL, c.id, c.id, CASE c.status WHEN 'active' THEN 'published'
           WHEN 'dissolved' THEN 'withdrawn' ELSE 'draft' END
    FROM cluster c WHERE c.id > 2
)
INSERT INTO offer (equipment_id, cluster_id, timezone, publication_status, published_at)
SELECT equipment_id, cluster_id,
       (ARRAY['Europe/Moscow', 'Europe/Berlin', 'Asia/Novosibirsk', 'Asia/Yekaterinburg'])[1 + variant % 4],
       status, CASE WHEN status <> 'draft' THEN now() - (380 + variant % 60) * interval '1 day' END
FROM catalog ORDER BY equipment_id NULLS LAST, cluster_id;

-- Несколько соседних окон на предложение и отдельные тарифы на будни и выходные.
INSERT INTO availability_period (offer_id, starts_at, ends_at)
SELECT o.id, date_trunc('day', now(), 'UTC') - interval '168 hours' + n * interval '4320 hours',
       date_trunc('day', now(), 'UTC') - interval '168 hours' + (n + 1) * interval '4320 hours'
FROM offer o CROSS JOIN generate_series(-2, 1) AS g(n)
WHERE o.id > 9 AND o.publication_status = 'published';

INSERT INTO tariff (offer_id, day_of_week, time_from, time_to, price_per_hour)
SELECT o.id, d.day, t.starts, t.ends,
       round((20 + o.id % 81 + COALESCE(e.ram_gb, 256) / 4) * t.rate
             * CASE WHEN d.day >= 6 THEN 0.85 ELSE 1 END, 2)
FROM offer o LEFT JOIN equipment e ON e.id = o.equipment_id
CROSS JOIN generate_series(1, 7) AS d(day)
CROSS JOIN (VALUES ('00:00'::time, '07:00'::time, 0.65),
                   ('07:00'::time, '22:00'::time, 1.0),
                   ('22:00'::time, '24:00'::time, 0.75)) AS t(starts, ends, rate)
WHERE o.id > 9 AND o.publication_status = 'published';

-- В 08 индексов ещё нет. Временный индекс нужен только для расчёта 50 000 сумм.
CREATE INDEX seed_tariff ON tariff (offer_id, day_of_week);
ANALYZE tariff;

-- Импортируем готовую историю, включая уже завершённые и действующие договоры.
-- Вне этого блока пройти подтверждение можно только через проверку обязательств.
DO $seed$
BEGIN
ALTER TABLE rental DISABLE TRIGGER rental_confirm_check;

-- №1 с инцидентом, №2 без него, №4 ждёт подтверждения, №5 со страховкой.
WITH demo(n, offer_id, tenant_id, provider_id, status, day_offset, hour_utc, hours) AS (
    VALUES (1, 1, 3, 1, 'completed', -14, 7, 4),
           (2, 8, 6, 3, 'completed', -10, 7, 4),
           (3, 3, 5, 2, 'confirmed',   3, 9, 4),
           (4, 4, 3, 2, 'pending',     5, 9, 3),
           (5, 1, 2, 1, 'confirmed',   7, 13, 4),
           (6, 5, 6, 4, 'active',      0, 0, 2)
),
-- Аренды идут по отдельным слотам на предложение. Для разной нагрузки 30% запросов
-- направляются к первым 128 предложениям, остальные распределяются по каталогу.
-- Узлы активных кластеров в этом наборе арендуются через кластеры.
renters AS (
    SELECT id, row_number() OVER (ORDER BY id) AS num, count(*) OVER () AS total
    FROM account WHERE starts_with(login, 'bench_')
), rentable AS (
    SELECT o.id, COALESCE(e.owner_id, c.initiator_id) AS provider_id,
           row_number() OVER (ORDER BY o.id) AS num, count(*) OVER () AS total
    FROM offer o LEFT JOIN equipment e ON e.id = o.equipment_id
    LEFT JOIN cluster c ON c.id = o.cluster_id
    WHERE o.id > 9 AND o.publication_status = 'published'
      AND NOT EXISTS (SELECT 1 FROM cluster_inclusion i
                      WHERE i.equipment_id = o.equipment_id AND i.status = 'active')
), batches AS (
    SELECT n, o.id AS offer_id, o.provider_id, r.id AS tenant_id,
           row_number() OVER (PARTITION BY o.id ORDER BY n) - 1 AS slot,
           (n * 73 + o.id * 37) % 100 AS sample,
           (1 + n * 7 % 8) * interval '1 hour' + (n % 3) * interval '15 minutes' AS duration
    FROM generate_series(1, 50000) AS g(n)
    JOIN rentable o ON o.num = 1 + (n * 1777 + n / 10) %
        (CASE WHEN n % 10 < 3 THEN least(o.total, 128) ELSE o.total END)
    JOIN renters r ON r.num = 1 + (n * 467 + n / 7) % r.total
), states AS (
    SELECT b.*, CASE WHEN slot = 0 AND offer_id % 5 = 0 THEN 'active'
                     WHEN sample < 61 THEN 'completed'
                     WHEN sample < 80 THEN 'confirmed'
                     WHEN sample < 93 THEN 'pending' ELSE 'cancelled' END AS status
    FROM batches b
), schedule AS (
    SELECT n + 6 AS seq, offer_id, tenant_id, provider_id, status, duration, n % 21 AS age_days,
        CASE status
        WHEN 'active' THEN now() - interval '30 minutes'
        WHEN 'completed' THEN date_trunc('day', now(), 'UTC') - (24 + slot * 12 - n % 3) * interval '1 hour'
        ELSE date_trunc('day', now(), 'UTC') + (96 + slot * 12 + n % 3) * interval '1 hour'
    END AS starts_at
    FROM states
    UNION ALL
    SELECT n, offer_id, tenant_id, provider_id, status, hours * interval '1 hour', 0,
           CASE WHEN status = 'active' THEN now() - interval '30 minutes'
                ELSE date_trunc('day', now(), 'UTC') + (24 * day_offset + hour_utc) * interval '1 hour' END
    FROM demo
), new_rentals AS (
    INSERT INTO rental (offer_id, tenant_id, provider_id, starts_at, ends_at, agreed_cost,
                        accepted_terms, status, access_granted_at, access_revoked_at, created_at)
    SELECT offer_id, CASE WHEN tenant_id = provider_id THEN 1 ELSE tenant_id END, provider_id,
           starts_at, starts_at + duration, rental_cost(offer_id, starts_at, starts_at + duration),
           CASE WHEN seq <= 6 THEN 'Условия предложения приняты'
                ELSE 'Условия тестового предложения приняты' END, status,
           CASE WHEN status IN ('completed', 'active') THEN starts_at END,
           CASE WHEN status = 'completed' THEN starts_at + duration END,
           least(now(), starts_at - interval '1 hour') - age_days * interval '1 day'
    FROM schedule ORDER BY seq
    RETURNING id, offer_id
)
INSERT INTO rental_resource (rental_id, equipment_id)
SELECT r.id, o.equipment_id
FROM new_rentals r JOIN offer o ON o.id = r.offer_id WHERE o.equipment_id IS NOT NULL
UNION ALL
SELECT r.id, i.equipment_id
FROM new_rentals r JOIN offer o ON o.id = r.offer_id
JOIN cluster_inclusion i ON i.cluster_id = o.cluster_id AND i.status = 'active';

ALTER TABLE rental ENABLE TRIGGER rental_confirm_check;
END;
$seed$;
DROP INDEX seed_tariff;

INSERT INTO incident (rental_id, reporter_id, description, clause_reference) VALUES
    (1, 3, 'Во время аренды сервер был недоступен около часа', 'Страховое соглашение, п. 2.1');
INSERT INTO incident_evidence (incident_id, description, file_reference) VALUES
    (1, 'Снимок экрана с ошибкой подключения', 'evidence/incident1-screenshot.png');

INSERT INTO incident (rental_id, reporter_id, description, status, created_at)
SELECT id, tenant_id, (ARRAY['Проблема с сетью', 'Сбой GPU', 'Недоступна среда'])[1 + id % 3],
       CASE WHEN status = 'active' OR id % 5 = 0 THEN 'registered'
            WHEN id % 7 = 0 THEN 'rejected' ELSE 'resolved' END, starts_at
FROM rental WHERE offer_id > 9 AND status IN ('completed', 'active') AND id % 11 = 0;

-- Связанные данные для финансовой истории, личного кабинета и запросов по инцидентам.
INSERT INTO deposit (rental_id, account_id, party, amount, status, rules_version,
                     account_age_days, completed_rentals, violation_count, trust_score)
-- У завершённых аренд с открытым инцидентом залоги остаются удержанными.
SELECT r.id, a.id, p.party, round(r.agreed_cost * (0.08 + (a.id % 12) * 0.01), 2),
       CASE WHEN r.status = 'completed' AND NOT EXISTS (
           SELECT 1 FROM incident i WHERE i.rental_id = r.id AND i.status = 'registered')
            THEN 'returned' ELSE 'held' END,
       'bench-v1', (r.created_at::date - a.created_at::date), (r.id + a.id) % 30,
       a.violation_count, a.trust_score
FROM rental r
CROSS JOIN LATERAL (VALUES (r.tenant_id, 'tenant'), (r.provider_id, 'provider')) AS p(account_id, party)
JOIN account a ON a.id = p.account_id
WHERE r.status IN ('completed', 'active', 'confirmed');

INSERT INTO financial_operation (account_id, rental_id, deposit_id, operation_type, amount,
                                 status, request_identifier, created_at)
SELECT tenant_id, id, NULL, 'rental_payment', agreed_cost,
       CASE WHEN status = 'cancelled' THEN 'failed' ELSE 'done' END,
       md5('bench-payment-' || id)::uuid, created_at
FROM rental
WHERE status IN ('completed', 'active', 'confirmed') OR (status = 'cancelled' AND id % 4 = 0)
UNION ALL
SELECT d.account_id, d.rental_id, d.id, op.kind, d.amount, 'done',
       md5('bench-' || op.kind || '-' || d.id)::uuid,
       CASE WHEN op.kind = 'deposit_return' THEN r.ends_at ELSE r.created_at END
FROM deposit d JOIN rental r ON r.id = d.rental_id
CROSS JOIN (VALUES ('deposit_hold'), ('deposit_return')) AS op(kind)
WHERE op.kind = 'deposit_hold' OR d.status = 'returned';

INSERT INTO insurance_agreement (rental_id, version, agreement_text, tenant_signed_at, provider_signed_at)
SELECT id, 'bench-v1', 'Покрываются отказы оборудования на период аренды', created_at, created_at
FROM rental WHERE id = 5 OR (id % 7 = 0 AND status IN ('completed', 'active', 'confirmed'));

INSERT INTO incident_evidence (incident_id, description, file_reference)
SELECT i.id, 'Журнал событий', 'test-evidence/' || i.id || '.log'
FROM incident i JOIN rental r ON r.id = i.rental_id WHERE r.offer_id > 9 AND i.id % 4 <> 0;

-- Часть заявок на вывод связана с запланированной арендой и пока не подтверждена.
INSERT INTO withdrawal_request (equipment_id, provider_id, reason, withdrawal_from, withdrawal_to, status)
SELECT rr.equipment_id, e.owner_id, 'Плановое обслуживание', r.starts_at,
       r.ends_at + interval '12 hours', 'submitted'
FROM rental r JOIN rental_resource rr ON rr.rental_id = r.id JOIN equipment e ON e.id = rr.equipment_id
WHERE r.offer_id > 9 AND r.status = 'confirmed' AND r.id % 17 = 0;

-- Подтверждённый вывод планируется после всех сгенерированных аренд.
INSERT INTO withdrawal_request (equipment_id, provider_id, reason, withdrawal_from, withdrawal_to, status)
SELECT e.id, e.owner_id, 'Модернизация сервера', now() + interval '200 days',
       CASE WHEN e.id % 2 = 0 THEN now() + interval '210 days' END,
       CASE WHEN e.id % 5 = 0 THEN 'cancelled' ELSE 'confirmed' END
FROM equipment e JOIN account a ON a.id = e.owner_id
WHERE starts_with(a.login, 'bench_') AND e.id % 7 = 0;

INSERT INTO rental_settlement (withdrawal_id, rental_id, response_deadline)
SELECT w.id, r.id, w.withdrawal_from - interval '1 day'
FROM withdrawal_request w JOIN rental_resource rr ON rr.equipment_id = w.equipment_id
JOIN rental r ON r.id = rr.rental_id
WHERE w.status = 'submitted' AND r.status IN ('confirmed', 'active')
  AND r.starts_at < w.withdrawal_to AND w.withdrawal_from < r.ends_at;

INSERT INTO notification (account_id, kind, object_type, object_id, text, created_at, read_at)
SELECT tenant_id, CASE status WHEN 'cancelled' THEN 'rental_cancelled' ELSE 'rental' END,
       'rental', id, CASE status WHEN 'confirmed' THEN 'Аренда подтверждена'
                      WHEN 'pending' THEN 'Аренда ожидает подтверждения'
                      WHEN 'active' THEN 'Началась аренда'
                      WHEN 'cancelled' THEN 'Аренда отменена' ELSE 'Аренда завершена' END,
       CASE WHEN status = 'completed' THEN ends_at WHEN status = 'active' THEN starts_at ELSE created_at END,
       CASE WHEN id % 4 <> 0 THEN now() END
FROM rental WHERE id <= 6 OR id % 5 <> 0
UNION ALL
SELECT r.tenant_id, 'withdrawal', 'withdrawal_request', s.withdrawal_id, 'Планируется обслуживание оборудования',
       now(), NULL
FROM rental_settlement s JOIN rental r ON r.id = s.rental_id;

INSERT INTO audit_log (account_id, action_type, object_type, object_id, result, created_at)
SELECT tenant_id,
       CASE WHEN status IN ('completed', 'confirmed', 'active') THEN 'rental_confirm' ELSE 'rental_create' END,
       'rental', id, 'success', created_at
FROM rental
UNION ALL
SELECT provider_id, 'withdrawal_submit', 'withdrawal_request', id, 'success', created_at
FROM withdrawal_request;

ANALYZE account, equipment, cluster, cluster_inclusion, inclusion_consent, offer,
        availability_period, tariff, rental, rental_resource, deposit, financial_operation,
        insurance_agreement, incident, incident_evidence, withdrawal_request,
        rental_settlement, notification, audit_log;
