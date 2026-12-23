-- Однократное обновление установленной версии без пересоздания таблиц.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout='8s';
\ir 02_triggers.sql
\ir 03_functions.sql
\ir 09_repair_seed.sql
COMMIT;
