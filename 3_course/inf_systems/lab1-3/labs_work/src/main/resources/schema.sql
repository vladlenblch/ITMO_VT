CREATE TABLE IF NOT EXISTS coordinates (
    id BIGSERIAL PRIMARY KEY CHECK (id > 0),
    x REAL NOT NULL CHECK (x > -434 AND x < 'Infinity'::real),
    y INTEGER NOT NULL CHECK (y > -990)
);

CREATE TABLE IF NOT EXISTS locations (
    id BIGSERIAL PRIMARY KEY CHECK (id > 0),
    x BIGINT NOT NULL,
    y INTEGER NOT NULL,
    z BIGINT NOT NULL,
    name TEXT CHECK (name ~ '[^[:space:]]')
);

CREATE TABLE IF NOT EXISTS persons (
    id BIGSERIAL PRIMARY KEY CHECK (id > 0),
    name TEXT NOT NULL CHECK (name ~ '[^[:space:]]'),
    eye_color VARCHAR(20) NOT NULL CHECK (eye_color IN ('RED', 'YELLOW', 'WHITE')),
    hair_color VARCHAR(20) NOT NULL CHECK (hair_color IN ('RED', 'YELLOW', 'WHITE')),
    location_id BIGINT NOT NULL REFERENCES locations(id),
    birthday DATE,
    passport_id TEXT NOT NULL CHECK (char_length(passport_id) >= 6 AND passport_id ~ '[^[:space:]]'),
    nationality VARCHAR(20) NOT NULL CHECK (nationality IN ('USA', 'CHINA', 'VATICAN', 'SOUTH_KOREA'))
);

CREATE TABLE IF NOT EXISTS study_groups (
    id SERIAL PRIMARY KEY CHECK (id > 0),
    version BIGINT NOT NULL DEFAULT 0,
    name TEXT NOT NULL CHECK (name ~ '[^[:space:]]'),
    coordinates_id BIGINT NOT NULL REFERENCES coordinates(id),
    creation_date TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    students_count INTEGER NOT NULL CHECK (students_count > 0),
    expelled_students INTEGER NOT NULL CHECK (expelled_students > 0),
    transferred_students BIGINT NOT NULL CHECK (transferred_students > 0),
    form_of_education VARCHAR(30) NOT NULL CHECK (form_of_education IN ('DISTANCE_EDUCATION', 'FULL_TIME_EDUCATION', 'EVENING_CLASSES')),
    should_be_expelled BIGINT NOT NULL CHECK (should_be_expelled > 0),
    average_mark REAL NOT NULL CHECK (average_mark > 0 AND average_mark < 'Infinity'::real),
    semester VARCHAR(20) CHECK (semester IN ('FIRST', 'SECOND', 'THIRD', 'FIFTH', 'SEVENTH')),
    group_admin_id BIGINT REFERENCES persons(id)
);

ALTER TABLE study_groups ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS app_users (
    id BIGSERIAL PRIMARY KEY CHECK (id > 0),
    login TEXT NOT NULL CHECK (login ~ '[^[:space:]]')
);

CREATE TABLE IF NOT EXISTS import_operations (
    id BIGSERIAL PRIMARY KEY CHECK (id > 0),
    status VARCHAR(20) NOT NULL CHECK (status IN ('PROCESSING', 'SUCCESS', 'FAILED')),
    user_id BIGINT NOT NULL REFERENCES app_users(id),
    added_count INTEGER,
    file_name TEXT,
    object_key TEXT,
    started_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((status = 'SUCCESS' AND added_count IS NOT NULL AND added_count >= 0)
        OR (status <> 'SUCCESS' AND added_count IS NULL))
);

ALTER TABLE import_operations
    ADD COLUMN IF NOT EXISTS file_name TEXT,
    ADD COLUMN IF NOT EXISTS object_key TEXT,
    ADD COLUMN IF NOT EXISTS error_message TEXT,
    ADD COLUMN IF NOT EXISTS db_count INTEGER,
    ADD COLUMN IF NOT EXISTS started_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

CREATE TABLE IF NOT EXISTS import_commit_decisions (
    operation_id BIGINT PRIMARY KEY REFERENCES import_operations(id) ON DELETE CASCADE,
    commit_decided BOOLEAN NOT NULL
);
