-- Run with psql -v runtime_role=... as the table owner after Flyway V2.
-- Use a dedicated non-owner role with no inherited privileges.
\set ON_ERROR_STOP on
BEGIN;
GRANT USAGE ON SCHEMA public TO :"runtime_role";
GRANT SELECT, INSERT, UPDATE ON public.workbench_record TO :"runtime_role";
GRANT SELECT, INSERT, UPDATE, DELETE ON public.generation_job TO :"runtime_role";
GRANT SELECT, INSERT ON public.generation_request TO :"runtime_role";
COMMIT;
