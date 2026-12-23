-- Свободно ли оборудование на весь период.
CREATE OR REPLACE FUNCTION is_equipment_free(
    p_equipment bigint,
    p_start timestamptz,
    p_end timestamptz,
    p_exclude_rental bigint DEFAULT NULL
) RETURNS boolean
LANGUAGE sql AS $$
    SELECT EXISTS (SELECT 1 FROM equipment
                   WHERE id = p_equipment AND status = 'available')
       AND NOT EXISTS (SELECT 1
                       FROM rental_resource rr JOIN rental r ON r.id = rr.rental_id
                       WHERE rr.equipment_id = p_equipment
                         AND r.status IN ('confirmed', 'active')
                         AND r.id IS DISTINCT FROM p_exclude_rental
                         AND r.starts_at < p_end AND r.ends_at > p_start)
       AND NOT EXISTS (SELECT 1 FROM withdrawal_request
                       WHERE equipment_id = p_equipment AND status = 'confirmed'
                         AND withdrawal_from < p_end
                         AND COALESCE(withdrawal_to, 'infinity'::timestamptz) > p_start);
$$;

-- Доступность свободного оборудования в рамках предложения.
-- Без номера предложения проверяются все предложения и активные кластеры.
CREATE OR REPLACE FUNCTION is_equipment_available(
    p_equipment bigint,
    p_start timestamptz,
    p_end timestamptz,
    p_exclude_rental bigint DEFAULT NULL,
    p_offer bigint DEFAULT NULL
) RETURNS boolean
LANGUAGE sql AS $$
    WITH matching_offers AS (
        SELECT o.equipment_id, o.cluster_id
        FROM offer o
        WHERE (p_offer IS NULL OR o.id = p_offer)
          AND (o.publication_status='published' OR EXISTS (
              SELECT 1 FROM rental r WHERE r.id=p_exclude_rental AND r.offer_id=o.id
                AND r.status IN ('confirmed','active')))
          AND (SELECT range_agg(tstzrange(ap.starts_at,ap.ends_at)) FROM availability_period ap
               WHERE ap.offer_id=o.id) @> tstzrange(p_start,p_end)
    )
    SELECT is_equipment_free(p_equipment, p_start, p_end, p_exclude_rental)
       AND (EXISTS (SELECT 1 FROM matching_offers WHERE equipment_id = p_equipment)
            OR EXISTS (SELECT 1
                       FROM cluster_inclusion i JOIN cluster c ON c.id = i.cluster_id
                       WHERE i.equipment_id = p_equipment
                         AND i.status = 'active' AND c.status = 'active'
                         AND (p_offer IS NULL OR EXISTS (
                             SELECT 1 FROM matching_offers WHERE cluster_id = i.cluster_id))
                         AND i.available_from <= p_start AND i.available_to >= p_end));
$$;

-- Единый расчёт для каталога, договора и тестовых данных.
CREATE OR REPLACE FUNCTION rental_cost(p_offer bigint, p_start timestamptz, p_end timestamptz)
RETURNS numeric LANGUAGE plpgsql STABLE AS $$
DECLARE
    cost numeric := 0;
    price numeric;
    zone_name text;
    local_time timestamp;
    v_until timestamptz;
    v_start timestamptz := p_start;
BEGIN
    IF p_start >= p_end OR NOT isfinite(p_start) OR NOT isfinite(p_end) THEN RETURN NULL; END IF;
    SELECT timezone INTO STRICT zone_name FROM offer WHERE id=p_offer;
    WHILE v_start < p_end LOOP
        local_time := v_start AT TIME ZONE zone_name;
        -- Перевод часов может совпасть с началом часа по местному времени или по UTC.
        SELECT t.price_per_hour, LEAST(p_end, v_start + (t.time_to - local_time::time),
                                      v_start + interval '1 hour' - (local_time - date_trunc('hour', local_time)),
                                      date_trunc('hour', v_start, 'UTC') + interval '1 hour')
        INTO price, v_until FROM tariff t
        WHERE t.offer_id = p_offer
          AND t.day_of_week = EXTRACT(ISODOW FROM local_time)::integer
          AND local_time::time >= t.time_from AND local_time::time < t.time_to
        ORDER BY t.time_from LIMIT 1;
        IF price IS NULL THEN RETURN NULL; END IF;
        cost := cost + price * EXTRACT(EPOCH FROM (v_until - v_start));
        v_start := v_until;
    END LOOP;
    RETURN round(cost / 3600, 2);
END;
$$;

CREATE OR REPLACE FUNCTION deposit_quote(p_account bigint, p_party text, p_cost numeric)
RETURNS TABLE(amount numeric, age_days integer, completed integer, violations integer, trust numeric)
LANGUAGE sql STABLE AS $$
    WITH profile AS (
        SELECT greatest(0, current_date - a.created_at::date) age, a.violation_count n, a.trust_score score,
               (SELECT count(*)::int FROM rental r WHERE r.status='completed'
                AND CASE WHEN p_party='tenant' THEN r.tenant_id ELSE r.provider_id END=p_account) total
        FROM account a WHERE a.id=p_account
    )
    SELECT round(p_cost * 0.10 * (1 + CASE WHEN age < 30 THEN .5 ELSE 0 END
           + .2 * n + CASE WHEN score < 30 THEN .3 ELSE 0 END - least(.3, .02 * total)), 2),
           age, total, n, score FROM profile;
$$;

-- UC-01. Оформление и подтверждение ранее созданной заявки.
CREATE OR REPLACE PROCEDURE uc_rent_compute(
    p_offer_id bigint, p_tenant_id bigint, p_start timestamptz, p_end timestamptz,
    INOUT p_rental_id bigint DEFAULT NULL
)
LANGUAGE plpgsql AS $$
DECLARE
    contract rental%ROWTYPE;
    owner bigint;
    equipment_ids bigint[];
    member bigint;
    payer bigint;
    side text;
    cost numeric;
    paid numeric;
    reserve deposit%ROWTYPE;
BEGIN
    IF p_rental_id IS NOT NULL THEN
        SELECT * INTO contract FROM rental WHERE id=p_rental_id FOR UPDATE;
        IF NOT FOUND OR contract.status <> 'pending' THEN
            RAISE EXCEPTION 'Аренда не найдена или уже обработана';
        END IF;
        p_offer_id := contract.offer_id;
        p_tenant_id := contract.tenant_id;
        p_start := contract.starts_at;
        p_end := contract.ends_at;
    END IF;
    IF p_start IS NULL OR p_end IS NULL OR NOT isfinite(p_end) OR p_start < now() OR p_start >= p_end THEN
        RAISE EXCEPTION 'Выберите будущий период аренды';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM account WHERE id=p_tenant_id) THEN
        RAISE EXCEPTION 'Арендатор не найден';
    END IF;
    PERFORM 1 FROM offer WHERE id=p_offer_id AND publication_status='published' FOR SHARE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Предложение не опубликовано'; END IF;
    PERFORM 1 FROM cluster WHERE id=(SELECT cluster_id FROM offer WHERE id=p_offer_id) FOR SHARE;
    SELECT coalesce(e.owner_id,c.initiator_id), array_agg(coalesce(e.id,i.equipment_id) ORDER BY i.equipment_id)
    INTO owner,equipment_ids FROM offer o LEFT JOIN equipment e ON e.id=o.equipment_id
    LEFT JOIN cluster c ON c.id=o.cluster_id AND c.status='active'
    LEFT JOIN cluster_inclusion i ON i.cluster_id=c.id AND i.status='active'
    WHERE o.id=p_offer_id AND (e.id IS NOT NULL OR i.id IS NOT NULL) GROUP BY 1;
    IF owner IS NULL THEN RAISE EXCEPTION 'У предложения нет активных узлов'; END IF;
    IF owner=p_tenant_id THEN RAISE EXCEPTION 'Нельзя арендовать своё предложение'; END IF;
    FOREACH member IN ARRAY equipment_ids LOOP
        PERFORM 1 FROM equipment WHERE id=member FOR UPDATE;
        IF NOT is_equipment_available(member,p_start,p_end,NULL,p_offer_id) THEN
            RAISE EXCEPTION 'Узел №% занят или недоступен. Выберите другой период', member;
        END IF;
    END LOOP;
    cost := rental_cost(p_offer_id,p_start,p_end);
    IF cost IS NULL THEN RAISE EXCEPTION 'Тариф не покрывает весь период'; END IF;
    IF p_rental_id IS NULL THEN
        IF cost <= 0 THEN RAISE EXCEPTION 'Стоимость меньше копейки. Увеличьте период'; END IF;
        INSERT INTO rental(offer_id,tenant_id,provider_id,starts_at,ends_at,agreed_cost,accepted_terms)
        VALUES (p_offer_id,p_tenant_id,owner,p_start,p_end,cost,'Условия предложения приняты')
        RETURNING id INTO p_rental_id;
        INSERT INTO rental_resource SELECT p_rental_id,unnest(equipment_ids);
    ELSE
        cost := contract.agreed_cost;
        IF cost <= 0 OR owner <> contract.provider_id THEN RAISE EXCEPTION 'Проверьте сумму и владельца договора'; END IF;
    END IF;

    -- Учебная оплата. Используем ожидающий платёж, проведённые операции не изменяем.
    SELECT coalesce(sum(amount),0) INTO paid FROM financial_operation
        WHERE rental_id=p_rental_id AND operation_type='rental_payment' AND status='done' AND account_id=p_tenant_id;
    IF paid < cost THEN
        UPDATE financial_operation SET status='done', amount=cost-paid
        WHERE id=(SELECT id FROM financial_operation WHERE rental_id=p_rental_id AND account_id=p_tenant_id
                  AND operation_type='rental_payment' AND status='pending' ORDER BY id LIMIT 1);
        IF NOT FOUND THEN
            INSERT INTO financial_operation(account_id,rental_id,operation_type,amount,status,request_identifier)
            VALUES (p_tenant_id,p_rental_id,'rental_payment',cost-paid,'done',gen_random_uuid());
        END IF;
    END IF;
    FOREACH payer IN ARRAY ARRAY[p_tenant_id,owner] LOOP
        side := CASE WHEN payer=p_tenant_id THEN 'tenant' ELSE 'provider' END;
        INSERT INTO deposit(rental_id,account_id,party,amount,rules_version,account_age_days,
                            completed_rentals,violation_count,trust_score)
        SELECT p_rental_id,payer,side,q.amount,'v1',q.age_days,q.completed,q.violations,q.trust
        FROM deposit_quote(payer,side,cost) q ON CONFLICT (rental_id,party) DO NOTHING;
        SELECT * INTO STRICT reserve FROM deposit
        WHERE rental_id=p_rental_id AND party=side AND account_id=payer;
        IF reserve.status='pending' THEN
            IF reserve.amount>0 THEN
                INSERT INTO financial_operation(account_id,rental_id,deposit_id,operation_type,amount,status,request_identifier)
                VALUES (payer,p_rental_id,reserve.id,'deposit_hold',reserve.amount,'done',gen_random_uuid());
            END IF;
            UPDATE deposit SET status='held' WHERE id=reserve.id;
        END IF;
        INSERT INTO notification(account_id,kind,object_type,object_id,text)
        VALUES(payer,'rental','rental',p_rental_id,'Аренда подтверждена. Ваш залог ' || reserve.amount || ' ₽');
    END LOOP;
    UPDATE rental SET status='confirmed' WHERE id=p_rental_id;
    INSERT INTO audit_log(account_id,action_type,object_type,object_id,result)
    VALUES (CASE WHEN contract.id IS NULL THEN p_tenant_id ELSE owner END,'rental_confirm','rental',p_rental_id,'success');
END;
$$;

-- Плановое обновление и возврат залогов при отсутствии открытого инцидента.
CREATE OR REPLACE FUNCTION refresh_rentals() RETURNS void LANGUAGE plpgsql AS $$
BEGIN
    -- Временное обслуживание учитывается при поиске только на указанный период.
    WITH retired AS (
        UPDATE equipment e SET status='unavailable' FROM withdrawal_request w
        WHERE w.equipment_id=e.id AND w.status='confirmed' AND w.withdrawal_from<=now()
          AND w.withdrawal_to IS NULL AND e.status='available'
        RETURNING e.id
    )
    UPDATE offer SET publication_status='withdrawn'
    WHERE publication_status='published' AND (equipment_id IN (SELECT id FROM retired) OR cluster_id IN (
        SELECT cluster_id FROM cluster_inclusion WHERE status='active' AND equipment_id IN (SELECT id FROM retired)));

    UPDATE rental SET status='cancelled' WHERE status='pending' AND starts_at<=now();
    UPDATE financial_operation f SET status='failed' FROM rental r
    WHERE r.id=f.rental_id AND r.status='cancelled' AND f.status='pending';
    UPDATE rental SET status='active',access_granted_at=starts_at,access_revoked_at=NULL
        WHERE status='confirmed' AND starts_at<=now() AND ends_at>now();
    UPDATE rental SET status='completed',access_granted_at=coalesce(access_granted_at,starts_at),
                      access_revoked_at=greatest(ends_at,access_granted_at)
        WHERE status IN ('active','confirmed') AND ends_at<=now();
    WITH released AS (
        UPDATE deposit d SET status='returned' FROM rental r
        WHERE d.rental_id=r.id AND d.status='held' AND r.status='completed'
          AND NOT EXISTS (SELECT 1 FROM incident i WHERE i.rental_id=r.id AND i.status='registered')
          AND (d.amount=0 OR EXISTS (SELECT 1 FROM financial_operation f WHERE f.deposit_id=d.id
               AND f.operation_type='deposit_hold' AND f.status='done' AND f.amount=d.amount))
        RETURNING d.*
    ), payments AS (
        INSERT INTO financial_operation(account_id,rental_id,deposit_id,operation_type,amount,status,request_identifier)
        SELECT account_id,rental_id,id,'deposit_return',amount,'done',gen_random_uuid() FROM released d
        WHERE d.amount>0 AND NOT EXISTS (SELECT 1 FROM financial_operation WHERE deposit_id=d.id
            AND operation_type='deposit_return' AND status='done')
        RETURNING account_id,rental_id,amount
    )
    INSERT INTO notification(account_id,kind,object_type,object_id,text)
    SELECT account_id,'deposit','rental',rental_id,'Возвращён залог '||amount||' ₽' FROM payments;
END;
$$;

-- UC-02. Вывести оборудование из эксплуатации.
CREATE OR REPLACE PROCEDURE uc_withdraw_equipment(
    p_equipment bigint, p_provider bigint, p_reason text,
    p_from timestamptz, p_to timestamptz, p_response_deadline timestamptz,
    INOUT p_id bigint DEFAULT NULL
)
LANGUAGE plpgsql AS $$
BEGIN
    IF p_id IS NOT NULL THEN
        PERFORM 1 FROM equipment WHERE id=p_equipment AND owner_id=p_provider FOR UPDATE;
        IF NOT FOUND THEN RAISE EXCEPTION 'Оборудование не принадлежит провайдеру'; END IF;
        UPDATE withdrawal_request SET status = 'confirmed'
        WHERE id=p_id AND equipment_id=p_equipment AND provider_id=p_provider AND status='submitted'
          AND coalesce(withdrawal_to,'infinity')>now()
          AND NOT EXISTS (SELECT 1 FROM rental_resource rr JOIN rental r ON r.id=rr.rental_id
              WHERE rr.equipment_id=p_equipment AND r.status IN ('confirmed','active')
                AND r.starts_at<coalesce(withdrawal_to,'infinity') AND r.ends_at>withdrawal_from);
        IF NOT FOUND THEN RAISE EXCEPTION 'Проверьте статус, период и конфликты заявки'; END IF;
        RETURN;
    END IF;
    IF p_from<=now() OR p_to<=p_from OR p_response_deadline IS NULL OR p_response_deadline<=now() THEN
        RAISE EXCEPTION 'Проверьте период вывода и срок согласования';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM equipment WHERE id = p_equipment AND owner_id = p_provider) THEN
        RAISE EXCEPTION 'Оборудование не принадлежит провайдеру';
    END IF;
    INSERT INTO withdrawal_request (equipment_id, provider_id, reason, withdrawal_from, withdrawal_to)
    VALUES (p_equipment, p_provider, p_reason, p_from, p_to) RETURNING id INTO p_id;
    INSERT INTO rental_settlement (withdrawal_id, rental_id, response_deadline)
    SELECT p_id, r.id, p_response_deadline
    FROM rental r JOIN rental_resource rr ON rr.rental_id = r.id
    WHERE rr.equipment_id = p_equipment AND r.status IN ('confirmed', 'active')
      AND r.starts_at < COALESCE(p_to, 'infinity'::timestamptz) AND r.ends_at > p_from;
    INSERT INTO notification (account_id, kind, object_type, object_id, text)
    SELECT r.tenant_id, 'withdrawal', 'rental', r.id, 'Оборудование планируется вывести из эксплуатации'
    FROM rental_settlement s JOIN rental r ON r.id = s.rental_id
    WHERE s.withdrawal_id = p_id;
END;
$$;

-- UC-03. Создать вычислительный кластер.
CREATE OR REPLACE PROCEDURE uc_create_cluster(p_cluster bigint)
LANGUAGE plpgsql AS $$
DECLARE n record;
BEGIN
    PERFORM 1 FROM cluster WHERE id = p_cluster AND status = 'proposed' FOR NO KEY UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Проект кластера не найден';
    END IF;
    FOR n IN SELECT equipment_id, available_from, available_to FROM cluster_inclusion
             WHERE cluster_id = p_cluster AND status <> 'rejected'
             ORDER BY equipment_id
    LOOP
        PERFORM 1 FROM equipment WHERE id = n.equipment_id FOR UPDATE;
        IF n.available_to<=now() OR NOT is_equipment_free(n.equipment_id, greatest(n.available_from,now()), n.available_to) THEN
            RAISE EXCEPTION 'Узел кластера % недоступен на заявленный период', n.equipment_id;
        END IF;
    END LOOP;
    UPDATE cluster SET status = 'active' WHERE id = p_cluster;
    UPDATE cluster_inclusion SET status = 'active'
    WHERE cluster_id = p_cluster AND status = 'proposed';
END;
$$;

-- UC-04. Присоединиться к действующему кластеру.
CREATE OR REPLACE PROCEDURE uc_join_cluster(p_inclusion bigint, p_provider bigint)
LANGUAGE plpgsql AS $$
DECLARE
    n cluster_inclusion%ROWTYPE;
    v_cluster_id bigint;
BEGIN
    SELECT cluster_id INTO v_cluster_id FROM cluster_inclusion WHERE id = p_inclusion AND status = 'proposed';
    IF NOT FOUND THEN RAISE EXCEPTION 'Предложение узла не найдено'; END IF;
    PERFORM 1 FROM cluster WHERE id = v_cluster_id AND status = 'active' FOR NO KEY UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Кластер не активен';
    END IF;
    SELECT * INTO n FROM cluster_inclusion
    WHERE id = p_inclusion AND cluster_id = v_cluster_id AND status = 'proposed'
    FOR NO KEY UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Предложение узла не найдено'; END IF;
    PERFORM 1 FROM equipment WHERE id = n.equipment_id AND owner_id = p_provider FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Оборудование не принадлежит провайдеру'; END IF;
    IF n.available_to<=now() OR NOT is_equipment_free(n.equipment_id, greatest(n.available_from,now()), n.available_to) THEN
        RAISE EXCEPTION 'Оборудование недоступно на заявленный период';
    END IF;
    IF EXISTS (
        SELECT 1 FROM cluster_inclusion i JOIN equipment e ON e.id = i.equipment_id
        WHERE i.cluster_id = v_cluster_id AND (i.status = 'active' OR i.id = p_inclusion)
          AND NOT EXISTS (SELECT 1 FROM inclusion_consent c
                          WHERE c.inclusion_id = p_inclusion AND c.account_id = e.owner_id)
    ) THEN
        RAISE EXCEPTION 'Не все владельцы подтвердили присоединение узла';
    END IF;
    IF n.income_share + (SELECT COALESCE(sum(income_share), 0) FROM cluster_inclusion
                         WHERE cluster_id = v_cluster_id AND status = 'active') <> 100 THEN
        RAISE EXCEPTION 'Доли дохода должны составлять 100';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM cluster_inclusion WHERE cluster_id=v_cluster_id AND status='active'
                   HAVING greatest(max(available_from),n.available_from,now()) < least(min(available_to),n.available_to)) THEN
        RAISE EXCEPTION 'У узлов нет общего периода доступности';
    END IF;
    UPDATE cluster_inclusion SET status = 'active' WHERE id = p_inclusion;
END;
$$;
