-- Создание таблиц базы данных системы аренды вычислительных мощностей.
-- Целостность обеспечивается ограничениями DDL: PRIMARY KEY, FOREIGN KEY, UNIQUE, NOT NULL, CHECK. 
-- Более сложные правила находятся в 02_triggers.sql.

CREATE TABLE account (
    id               bigserial     PRIMARY KEY,
    login            varchar(64)   NOT NULL UNIQUE,
    password_hash    varchar(255)  NOT NULL,
    trust_score      numeric(5,2)  NOT NULL DEFAULT 50
                     CHECK (trust_score BETWEEN 0 AND 100),
    violation_count  integer       NOT NULL DEFAULT 0
                     CHECK (violation_count >= 0),
    created_at       timestamptz   NOT NULL DEFAULT now()
);

CREATE TABLE equipment (
    id                    bigserial     PRIMARY KEY,
    owner_id              bigint        NOT NULL REFERENCES account (id),
    cpu                   varchar(128)  NOT NULL,
    ram_gb                integer       NOT NULL CHECK (ram_gb > 0),
    gpu                   varchar(128),
    video_memory_gb       integer       CHECK (video_memory_gb >= 0),
    storage_gb            integer       NOT NULL CHECK (storage_gb > 0),
    network_mbps          integer       NOT NULL CHECK (network_mbps > 0),
    software_environment  varchar(255)  NOT NULL,
    status                varchar(16)   NOT NULL DEFAULT 'available'
                          CHECK (status IN ('available', 'unavailable'))
);

CREATE TABLE cluster (
    id                         bigserial    PRIMARY KEY,
    initiator_id               bigint       NOT NULL REFERENCES account (id),
    status                     varchar(16)  NOT NULL DEFAULT 'proposed'
                               CHECK (status IN ('proposed', 'active', 'dissolved')),
    responsibility_terms       text         NOT NULL,
    income_distribution_terms  text         NOT NULL,
    created_at                 timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE cluster_inclusion (
    id              bigserial     PRIMARY KEY,
    cluster_id      bigint        NOT NULL REFERENCES cluster (id),
    equipment_id    bigint        NOT NULL REFERENCES equipment (id),
    income_share    numeric(5,2)  NOT NULL CHECK (income_share > 0 AND income_share <= 100),
    available_from  timestamptz   NOT NULL,
    available_to    timestamptz   NOT NULL,
    status          varchar(16)   NOT NULL DEFAULT 'proposed'
                    CHECK (status IN ('proposed', 'active', 'rejected')),
    CHECK (available_from < available_to),
    UNIQUE (cluster_id, equipment_id)
);

CREATE TABLE cluster_join_proposal (
    inclusion_id               bigint  PRIMARY KEY REFERENCES cluster_inclusion (id) ON DELETE CASCADE,
    baseline                   text    NOT NULL,
    proposed_shares            text    NOT NULL,
    responsibility_terms       text    NOT NULL,
    income_distribution_terms  text    NOT NULL
);

CREATE TABLE inclusion_consent (
    id            bigserial    PRIMARY KEY,
    inclusion_id  bigint       NOT NULL REFERENCES cluster_inclusion (id) ON DELETE CASCADE,
    account_id    bigint       NOT NULL REFERENCES account (id),
    confirmed_at  timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (inclusion_id, account_id)
);

CREATE TABLE offer (
    id                  bigserial    PRIMARY KEY,
    equipment_id        bigint       REFERENCES equipment (id),
    cluster_id          bigint       REFERENCES cluster (id),
    timezone            varchar(64)  NOT NULL,
    publication_status  varchar(16)  NOT NULL DEFAULT 'draft'
                        CHECK (publication_status IN ('draft', 'published', 'withdrawn')),
    published_at        timestamptz,
    -- предложение относится ровно к одному объекту: оборудованию или кластеру
    CHECK ((equipment_id IS NULL) <> (cluster_id IS NULL)),
    CHECK (publication_status <> 'published' OR published_at IS NOT NULL)
);

CREATE TABLE availability_period (
    id         bigserial    PRIMARY KEY,
    offer_id   bigint       NOT NULL REFERENCES offer (id) ON DELETE CASCADE,
    starts_at  timestamptz  NOT NULL,
    ends_at    timestamptz  NOT NULL,
    CHECK (starts_at < ends_at)
);

CREATE TABLE tariff (
    id              bigserial     PRIMARY KEY,
    offer_id        bigint        NOT NULL REFERENCES offer (id) ON DELETE CASCADE,
    day_of_week     smallint      NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    time_from       time          NOT NULL,
    time_to         time          NOT NULL,
    price_per_hour  numeric(12,2) NOT NULL CHECK (price_per_hour > 0),
    CHECK (time_from < time_to)
);

CREATE TABLE rental (
    id                 bigserial     PRIMARY KEY,
    offer_id           bigint        NOT NULL REFERENCES offer (id),
    tenant_id          bigint        NOT NULL REFERENCES account (id),
    provider_id        bigint        NOT NULL REFERENCES account (id),
    starts_at          timestamptz   NOT NULL,
    ends_at            timestamptz   NOT NULL,
    agreed_cost        numeric(12,2) NOT NULL CHECK (agreed_cost >= 0),
    accepted_terms     text          NOT NULL,
    status             varchar(16)   NOT NULL DEFAULT 'pending'
                       CHECK (status IN ('pending', 'confirmed', 'active', 'completed', 'cancelled')),
    access_granted_at  timestamptz,
    access_revoked_at  timestamptz,
    created_at         timestamptz   NOT NULL DEFAULT now(),
    CHECK (starts_at < ends_at),
    CHECK (tenant_id <> provider_id),
    CHECK (access_revoked_at IS NULL
           OR (access_granted_at IS NOT NULL AND access_revoked_at >= access_granted_at))
);

CREATE TABLE rental_resource (
    rental_id     bigint  NOT NULL REFERENCES rental (id) ON DELETE CASCADE,
    equipment_id  bigint  NOT NULL REFERENCES equipment (id),
    PRIMARY KEY (rental_id, equipment_id)
);

CREATE TABLE deposit (
    id                 bigserial     PRIMARY KEY,
    rental_id          bigint        NOT NULL REFERENCES rental (id),
    account_id         bigint        NOT NULL REFERENCES account (id),
    party              varchar(16)   NOT NULL CHECK (party IN ('tenant', 'provider')),
    amount             numeric(12,2) NOT NULL CHECK (amount >= 0),
    status             varchar(16)   NOT NULL DEFAULT 'pending'
                       CHECK (status IN ('pending', 'held', 'returned', 'forfeited')),
    rules_version      varchar(16)   NOT NULL,
    account_age_days   integer       NOT NULL CHECK (account_age_days >= 0),
    completed_rentals  integer       NOT NULL CHECK (completed_rentals >= 0),
    violation_count    integer       NOT NULL CHECK (violation_count >= 0),
    trust_score        numeric(5,2)  NOT NULL CHECK (trust_score BETWEEN 0 AND 100),
    UNIQUE (rental_id, party)
);

CREATE TABLE insurance_agreement (
    id                  bigserial    PRIMARY KEY,
    rental_id           bigint       NOT NULL UNIQUE REFERENCES rental (id),
    version             varchar(16)  NOT NULL,
    agreement_text      text         NOT NULL,
    tenant_signed_at    timestamptz,
    provider_signed_at  timestamptz
);

CREATE TABLE financial_operation (
    id                  bigserial     PRIMARY KEY,
    account_id          bigint        NOT NULL REFERENCES account (id),
    rental_id           bigint        REFERENCES rental (id),
    deposit_id          bigint        REFERENCES deposit (id),
    operation_type      varchar(24)   NOT NULL
                        CHECK (operation_type IN ('rental_payment', 'deposit_hold', 'deposit_return',
                                                  'deposit_forfeit', 'insurance_compensation', 'income_payout')),
    amount              numeric(12,2) NOT NULL CHECK (amount > 0),
    status              varchar(16)   NOT NULL DEFAULT 'pending'
                        CHECK (status IN ('pending', 'done', 'failed')),
    request_identifier  uuid          NOT NULL UNIQUE,
    created_at          timestamptz   NOT NULL DEFAULT now()
);

CREATE TABLE incident (
    id                         bigserial    PRIMARY KEY,
    rental_id                  bigint       NOT NULL REFERENCES rental (id),
    reporter_id                bigint       NOT NULL REFERENCES account (id),
    compensation_operation_id  bigint       UNIQUE REFERENCES financial_operation (id),
    description                text         NOT NULL,
    status                     varchar(16)  NOT NULL DEFAULT 'registered'
                               CHECK (status IN ('registered', 'resolved', 'rejected')),
    clause_reference           varchar(255),
    created_at                 timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE incident_evidence (
    id              bigserial     PRIMARY KEY,
    incident_id     bigint        NOT NULL REFERENCES incident (id) ON DELETE CASCADE,
    description     text          NOT NULL,
    file_reference  varchar(255)  NOT NULL
);

CREATE TABLE withdrawal_request (
    id               bigserial    PRIMARY KEY,
    equipment_id     bigint       NOT NULL REFERENCES equipment (id),
    provider_id      bigint       NOT NULL REFERENCES account (id),
    reason           text         NOT NULL,
    withdrawal_from  timestamptz  NOT NULL,
    withdrawal_to    timestamptz,
    status           varchar(16)  NOT NULL DEFAULT 'submitted'
                     CHECK (status IN ('submitted', 'confirmed', 'cancelled')),
    created_at       timestamptz  NOT NULL DEFAULT now(),
    CHECK (withdrawal_to IS NULL OR withdrawal_to > withdrawal_from)
);

CREATE TABLE rental_settlement (
    id                  bigserial    PRIMARY KEY,
    withdrawal_id       bigint       NOT NULL REFERENCES withdrawal_request (id) ON DELETE CASCADE,
    rental_id           bigint       NOT NULL REFERENCES rental (id),
    response_deadline   timestamptz  NOT NULL,
    resolution          varchar(24)
                        CHECK (resolution IN ('shift_date', 'change_terms', 'replace_resources')),
    settlement_details  text,
    tenant_confirmed    boolean      NOT NULL DEFAULT false,
    provider_confirmed  boolean      NOT NULL DEFAULT false,
    UNIQUE (withdrawal_id, rental_id)
);

CREATE TABLE notification (
    id           bigserial    PRIMARY KEY,
    account_id   bigint       NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    kind         varchar(32)  NOT NULL,
    object_type  varchar(32)  NOT NULL,
    object_id    bigint       NOT NULL,
    text         text         NOT NULL,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    read_at      timestamptz
);

CREATE TABLE audit_log (
    id           bigserial    PRIMARY KEY,
    account_id   bigint       REFERENCES account (id),
    action_type  varchar(32)  NOT NULL,
    object_type  varchar(32)  NOT NULL,
    object_id    bigint       NOT NULL,
    result       varchar(16)  NOT NULL,
    created_at   timestamptz  NOT NULL DEFAULT now()
);
