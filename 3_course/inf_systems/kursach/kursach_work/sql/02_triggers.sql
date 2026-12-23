-- Четыре триггера для проверки бизнес-правил и защиты финансовых операций. 

-- T1. Финансовые операции не удаляются, исполненная операция не меняется
CREATE OR REPLACE FUNCTION trg_financial_protect() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Финансовые операции нельзя удалять';
    END IF;
    IF OLD.status = 'done' THEN
        RAISE EXCEPTION 'Исполненную финансовую операцию нельзя изменять (операция %)', OLD.id;
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE TRIGGER financial_operation_protect
    BEFORE UPDATE OR DELETE ON financial_operation
    FOR EACH ROW EXECUTE FUNCTION trg_financial_protect();

-- T2. Периоды доступности одного предложения не пересекаются
-- Границы [начало, конец)
CREATE OR REPLACE FUNCTION trg_availability_overlap() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM offer WHERE id = NEW.offer_id FOR NO KEY UPDATE;

    IF EXISTS (SELECT 1
               FROM availability_period p
               WHERE p.offer_id = NEW.offer_id
                 AND p.id IS DISTINCT FROM NEW.id
                 AND p.starts_at < NEW.ends_at
                 AND p.ends_at > NEW.starts_at) THEN
        RAISE EXCEPTION 'Период доступности пересекается с существующим (предложение %)', NEW.offer_id;
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE TRIGGER availability_period_no_overlap
    BEFORE INSERT OR UPDATE ON availability_period
    FOR EACH ROW EXECUTE FUNCTION trg_availability_overlap();

-- T3. Подтверждение аренды
-- Аренда подтверждается только если:
--   1) в аренде есть ресурсы и каждый из них доступен на весь период
--   2) аренда оплачена
--   3) внесены залоги обеих сторон
--   4) страховое соглашение, если оно есть, подписано обеими сторонами
CREATE OR REPLACE FUNCTION trg_rental_confirm() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_equipment bigint;
    v_cluster   bigint;
    v_paid      numeric;
    v_held      integer;
BEGIN
    IF TG_OP='INSERT' THEN RAISE EXCEPTION 'Сначала создайте заявку на аренду'; END IF;
    IF OLD.status='confirmed' AND NEW.status='active' AND
       (OLD.offer_id,OLD.starts_at,OLD.ends_at)=(NEW.offer_id,NEW.starts_at,NEW.ends_at) THEN RETURN NEW; END IF;
    IF NEW.agreed_cost <= 0 THEN RAISE EXCEPTION 'Стоимость должна быть больше нуля'; END IF;
    IF OLD.status='pending' AND NEW.starts_at<now() THEN RAISE EXCEPTION 'Начало аренды уже прошло'; END IF;
    IF NOT EXISTS (SELECT 1 FROM rental_resource WHERE rental_id = NEW.id) THEN
        RAISE EXCEPTION 'В аренде % нет ресурсов', NEW.id;
    END IF;

    SELECT cluster_id INTO v_cluster FROM offer WHERE id = NEW.offer_id FOR SHARE;
    IF v_cluster IS NOT NULL THEN
        PERFORM 1 FROM cluster WHERE id = v_cluster FOR SHARE;
        -- При переносе прежнего договора сохраняем согласованный состав узлов.
        IF (OLD.status='pending' OR OLD.offer_id<>NEW.offer_id)
           AND EXISTS (SELECT 1 FROM cluster_inclusion i
                   WHERE i.cluster_id = v_cluster AND i.status = 'active'
                     AND NOT EXISTS (SELECT 1 FROM rental_resource rr WHERE rr.rental_id = NEW.id
                                     AND rr.equipment_id = i.equipment_id)) THEN
            RAISE EXCEPTION 'В аренде % отсутствуют активные узлы кластера', NEW.id;
        END IF;
    END IF;

    FOR v_equipment IN
        SELECT equipment_id FROM rental_resource WHERE rental_id = NEW.id ORDER BY equipment_id
    LOOP
        PERFORM 1 FROM equipment WHERE id = v_equipment FOR UPDATE;
        IF NOT is_equipment_available(v_equipment, NEW.starts_at, NEW.ends_at, NEW.id, NEW.offer_id) THEN
            RAISE EXCEPTION 'Ресурс % недоступен в период аренды %', v_equipment, NEW.id;
        END IF;
    END LOOP;

    SELECT COALESCE(SUM(amount), 0) INTO v_paid
    FROM financial_operation
    WHERE rental_id = NEW.id AND account_id=NEW.tenant_id AND operation_type = 'rental_payment' AND status = 'done';
    IF v_paid < NEW.agreed_cost THEN
        RAISE EXCEPTION 'Аренда % не оплачена полностью: оплачено %, требуется %',
            NEW.id, v_paid, NEW.agreed_cost;
    END IF;

    SELECT COUNT(DISTINCT party) INTO v_held
    FROM deposit d WHERE rental_id=NEW.id AND status='held'
      AND account_id=CASE party WHEN 'tenant' THEN NEW.tenant_id ELSE NEW.provider_id END
      AND (d.amount=0 OR EXISTS (SELECT 1 FROM financial_operation f
           WHERE f.deposit_id=d.id AND f.rental_id=d.rental_id AND f.account_id=d.account_id
             AND f.operation_type='deposit_hold' AND f.status='done' AND f.amount=d.amount));
    IF v_held < 2 THEN
        RAISE EXCEPTION 'Для аренды % внесены не все залоги', NEW.id;
    END IF;

    IF EXISTS (SELECT 1 FROM insurance_agreement
               WHERE rental_id = NEW.id
                 AND (tenant_signed_at IS NULL OR provider_signed_at IS NULL)) THEN
        RAISE EXCEPTION 'Страховое соглашение аренды % подписано не обеими сторонами', NEW.id;
    END IF;

    RETURN NEW;
END;
$$;

CREATE OR REPLACE TRIGGER rental_confirm_check
    BEFORE INSERT OR UPDATE OF status,offer_id,starts_at,ends_at,accepted_terms ON rental
    FOR EACH ROW
    WHEN (NEW.status IN ('confirmed','active'))
    EXECUTE FUNCTION trg_rental_confirm();

-- T4. Кластер создается только после подтверждения состава всеми владельцами узлов
-- Доли дохода узлов в сумме составляют 100%
CREATE OR REPLACE FUNCTION trg_cluster_activate() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_nodes integer;
    v_share numeric;
BEGIN
    IF TG_OP='INSERT' THEN RAISE EXCEPTION 'Сначала создайте проект кластера'; END IF;
    IF NOT EXISTS (SELECT 1 FROM cluster_inclusion WHERE cluster_id=NEW.id AND status<>'rejected'
                   HAVING greatest(max(available_from),now()) < min(available_to)) THEN
        RAISE EXCEPTION 'У узлов нет общего периода доступности';
    END IF;
    SELECT COUNT(*), COALESCE(SUM(income_share), 0) INTO v_nodes, v_share
    FROM cluster_inclusion WHERE cluster_id = NEW.id AND status <> 'rejected';
    IF v_nodes < 2 THEN
        RAISE EXCEPTION 'В кластере % должно быть не менее двух узлов', NEW.id;
    END IF;
    IF v_share <> 100 THEN
        RAISE EXCEPTION 'Доли дохода узлов кластера % в сумме дают %, а не 100', NEW.id, v_share;
    END IF;
    IF EXISTS (SELECT 1
               FROM cluster_inclusion i
               JOIN equipment e ON e.id = i.equipment_id
               WHERE i.cluster_id = NEW.id
                 AND i.status <> 'rejected'
                 AND NOT EXISTS (SELECT 1 FROM inclusion_consent c
                                 WHERE c.inclusion_id = i.id AND c.account_id = e.owner_id)) THEN
        RAISE EXCEPTION 'Не все владельцы оборудования подтвердили состав кластера %', NEW.id;
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE TRIGGER cluster_activate_check
    BEFORE INSERT OR UPDATE OF status ON cluster
    FOR EACH ROW
    WHEN (NEW.status = 'active')
    EXECUTE FUNCTION trg_cluster_activate();
