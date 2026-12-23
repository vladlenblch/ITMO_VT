-- Для существующей базы после обновления функций и триггеров.
-- В старом 05 у первой оплаты был фиксированный UUID. Новая база этот блок пропускает.
DO $repair$
DECLARE
    old_start timestamptz := '2026-10-01 00:00+00';
    old_end   timestamptz := '2027-02-01 00:00+00';
    new_end   timestamptz := date_trunc('day', now(), 'UTC') + interval '1 year';
    demo_time timestamptz := date_trunc('day', now(), 'UTC') + interval '5 days 9 hours';
BEGIN
    IF NOT EXISTS (SELECT 1 FROM financial_operation WHERE rental_id = 1
                   AND request_identifier = '00000000-0000-0000-0000-0000000000a1') THEN
        RETURN;
    END IF;

    -- У первых двух договоров были залоги без записей об их удержании.
    INSERT INTO financial_operation (account_id, rental_id, deposit_id, operation_type,
                                     amount, status, request_identifier, created_at)
    SELECT d.account_id, d.rental_id, d.id, 'deposit_hold', d.amount, 'done',
           md5('bench-deposit_hold-' || d.id)::uuid, r.starts_at
    FROM deposit d JOIN rental r ON r.id = d.rental_id
    WHERE d.rental_id IN (1, 2) AND d.status = 'held'
      AND NOT EXISTS (SELECT 1 FROM financial_operation f
                      WHERE f.deposit_id = d.id AND f.operation_type = 'deposit_hold')
    ON CONFLICT (request_identifier) DO NOTHING;

    -- Старый генератор выставлял единую цену 20 + offer_id % 90 за час.
    -- Сохраняем договоры и платежи. Меняем только целиком исходные тестовые
    -- предложения, если все их аренды из старого генератора рассчитаны по этой ставке.
    WITH original AS (
        SELECT o.id, 20 + o.id % 90 AS hourly
        FROM offer o JOIN tariff t ON t.offer_id = o.id
        LEFT JOIN equipment e ON e.id = o.equipment_id
        LEFT JOIN cluster c ON c.id = o.cluster_id
        JOIN account a ON a.id = coalesce(e.owner_id, c.initiator_id)
        WHERE o.id BETWEEN 10 AND 5209 AND o.publication_status = 'published'
          AND starts_with(a.login, 'bench_')
          AND o.timezone = (ARRAY['Europe/Moscow', 'Europe/Berlin', 'Asia/Novosibirsk', 'Asia/Yekaterinburg'])
                           [1 + coalesce(e.id, c.id) % 4]
        GROUP BY o.id, e.ram_gb
        HAVING count(*) = 21 AND count(DISTINCT (t.day_of_week, t.time_from)) = 21
           AND bool_and(t.price_per_hour = round((20 + o.id % 81 + coalesce(e.ram_gb, 256) / 4)
               * CASE (t.time_from, t.time_to)
                     WHEN (time '00:00', time '07:00') THEN 0.65
                     WHEN (time '07:00', time '22:00') THEN 1.00
                     WHEN (time '22:00', time '24:00') THEN 0.75
                     ELSE 0 END
               * CASE WHEN t.day_of_week >= 6 THEN 0.85 ELSE 1 END, 2))
    ), unchanged AS (
        SELECT o.id, o.hourly FROM original o JOIN rental r ON r.offer_id = o.id
        GROUP BY o.id, o.hourly
        HAVING bool_and(r.id BETWEEN 7 AND 50006
                    AND r.accepted_terms = 'Условия тестового предложения приняты'
                    AND r.agreed_cost = round(o.hourly * extract(epoch FROM (r.ends_at - r.starts_at)) / 3600, 2))
    )
    UPDATE tariff t SET price_per_hour = o.hourly
    FROM unchanged o WHERE t.offer_id = o.id AND t.price_per_hour <> o.hourly;

    -- Продлеваем только исходные демонстрационные окна без новых включений и пересечений.
    UPDATE cluster_inclusion i
    SET available_to = new_end,
        available_from = CASE WHEN i.cluster_id = 2 AND i.status = 'proposed'
                              THEN date_trunc('day', now(), 'UTC') + interval '9 days'
                              ELSE i.available_from END
    WHERE i.id <= 5 AND i.cluster_id IN (1, 2) AND i.status IN ('active', 'proposed')
      AND i.available_from = old_start AND i.available_to = old_end AND new_end > old_end
      AND NOT EXISTS (SELECT 1 FROM cluster_inclusion n WHERE n.cluster_id = i.cluster_id AND n.id > 5);

    UPDATE availability_period p SET ends_at = new_end
    WHERE p.offer_id <= 9 AND p.starts_at = old_start AND p.ends_at = old_end AND new_end > old_end
      AND NOT EXISTS (SELECT 1 FROM availability_period a WHERE a.offer_id = p.offer_id
                      AND a.id <> p.id AND a.starts_at < new_end AND a.ends_at > old_start)
      AND (p.offer_id <> 9 OR NOT EXISTS (
          SELECT 1 FROM cluster_inclusion WHERE cluster_id = 1 AND status = 'active' AND available_to < new_end));

    -- Неоплаченный пример №4 переносим на свободный день по прежней ставке.
    UPDATE rental r SET starts_at = demo_time, ends_at = demo_time + interval '3 hours'
    WHERE r.id = 4 AND r.offer_id = 4 AND r.tenant_id = 3 AND r.provider_id = 2 AND r.status = 'pending'
      AND r.starts_at = '2026-11-15 09:00+00' AND r.ends_at = '2026-11-15 12:00+00'
      AND NOT EXISTS (SELECT 1 FROM financial_operation WHERE rental_id = r.id)
      AND rental_cost(4, demo_time, demo_time + interval '3 hours') = r.agreed_cost
      AND is_equipment_available(4, demo_time, demo_time + interval '3 hours', r.id, 4);

    -- У старой версии для оформленных через сайт договоров не было журнала и уведомлений.
    -- Фиксируем сверку текущей датой, без имитации действий пользователя задним числом.
    WITH checked AS (
        INSERT INTO audit_log(action_type,object_type,object_id,result)
        SELECT 'rental_reconciled','rental',r.id,'success' FROM rental r
        WHERE r.id>50006 AND r.status IN ('confirmed','active','completed')
          AND NOT EXISTS (SELECT 1 FROM audit_log l WHERE l.object_type='rental' AND l.object_id=r.id
                          AND l.action_type IN ('rental_confirm','rental_reconciled'))
          AND EXISTS (SELECT 1 FROM financial_operation f WHERE f.rental_id=r.id
                      AND f.operation_type='rental_payment' AND f.status='done' AND f.amount=r.agreed_cost)
        RETURNING object_id
    )
    INSERT INTO notification(account_id,kind,object_type,object_id,text)
    SELECT d.account_id,'rental','rental',d.rental_id,'Оплата аренды подтверждена. Сумма залога ' || d.amount || ' ₽'
    FROM checked c JOIN deposit d ON d.rental_id=c.object_id
    WHERE NOT EXISTS (SELECT 1 FROM notification n WHERE n.object_type='rental' AND n.object_id=d.rental_id
                      AND n.kind='rental' AND n.account_id=d.account_id);

    PERFORM refresh_rentals();

    -- У старых примеров без предложений даём время на ответ до планового обслуживания.
    UPDATE rental_settlement s SET response_deadline = now() + (w.withdrawal_from - now()) / 2
    FROM withdrawal_request w JOIN account a ON a.id = w.provider_id
    WHERE s.withdrawal_id = w.id AND w.status = 'submitted' AND w.reason = 'Плановое обслуживание'
      AND starts_with(a.login, 'bench_') AND s.rental_id BETWEEN 7 AND 50006
      AND s.resolution IS NULL AND s.response_deadline = w.withdrawal_from - interval '1 day'
      AND s.response_deadline <= now() AND w.withdrawal_from > now();
END;
$repair$;
