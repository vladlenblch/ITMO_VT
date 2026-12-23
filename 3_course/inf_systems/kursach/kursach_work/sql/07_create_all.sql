-- Создание базы данных: таблицы, триггеры, функции, индексы, тестовые данные.
-- Запуск: psql -h localhost -U <пользователь> -d <база> -f sql/07_create_all.sql
\set ON_ERROR_STOP on
BEGIN;
\ir 01_create_tables.sql
\ir 02_triggers.sql
\ir 03_functions.sql
\ir 04_indexes.sql
\ir 05_seed.sql
COMMIT;
