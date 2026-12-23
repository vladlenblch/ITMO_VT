-- Удаление всех объектов базы данных системы аренды вычислительных мощностей.
-- Удаляются только объекты этой системы: схема и посторонние таблицы не затрагиваются.
-- Триггеры и индексы удаляются вместе с таблицами.

DROP TABLE IF EXISTS
    audit_log,
    notification,
    rental_settlement,
    withdrawal_request,
    incident_evidence,
    incident,
    financial_operation,
    insurance_agreement,
    deposit,
    rental_resource,
    rental,
    tariff,
    availability_period,
    offer,
    inclusion_consent,
    cluster_join_proposal,
    cluster_inclusion,
    cluster,
    equipment,
    account
CASCADE;

-- Функции и процедуры: удаляются все объекты текущей схемы с перечисленными именами.
DO $$
DECLARE
    f record;
BEGIN
    FOR f IN
        SELECT p.oid::regprocedure AS signature, p.prokind
        FROM pg_proc p
        JOIN pg_namespace n ON n.oid = p.pronamespace
        WHERE n.nspname = current_schema()
          AND p.proname IN (
              'trg_audit_immutable', 'trg_financial_protect', 'trg_offer_timezone',
              'trg_availability_overlap', 'trg_deposit_party', 'trg_rental_confirm',
              'trg_withdrawal_confirm', 'trg_cluster_activate',
              'rental_cost', 'deposit_quote', 'refresh_rentals',
              'is_equipment_available', 'is_equipment_free',
              'uc_rent_compute', 'uc_withdraw_equipment',
              'uc_create_cluster', 'uc_join_cluster')
    LOOP
        IF f.prokind = 'p' THEN
            EXECUTE 'DROP PROCEDURE IF EXISTS ' || f.signature;
        ELSE
            EXECUTE 'DROP FUNCTION IF EXISTS ' || f.signature;
        END IF;
    END LOOP;
END;
$$;
