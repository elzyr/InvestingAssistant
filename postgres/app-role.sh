#!/bin/sh
# Idempotent: creates the application role and hands it the application objects
set -eu

if [ "$APP_DB_USER" = "$PGUSER" ]; then
  echo "APP_DB_USER must differ from DB_USER (the superuser)" >&2
  exit 1
fi

psql -v ON_ERROR_STOP=1 -v app_user="$APP_DB_USER" -v app_password="$APP_DB_PASSWORD" \
  -v db="$PGDATABASE" <<'SQL'
SELECT format('CREATE ROLE %I', :'app_user')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = :'app_user') \gexec
ALTER ROLE :"app_user" WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'app_password';
ALTER DATABASE :"db" OWNER TO :"app_user";
CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA public;
SELECT format('ALTER SCHEMA %I OWNER TO %I', nspname, :'app_user')
FROM pg_namespace WHERE nspname IN ('public', 'market_data') \gexec
SELECT format('ALTER TABLE %I.%I OWNER TO %I', schemaname, tablename, :'app_user')
FROM pg_tables WHERE schemaname IN ('public', 'market_data') \gexec
SELECT format('ALTER VIEW %I.%I OWNER TO %I', schemaname, viewname, :'app_user')
FROM pg_views WHERE schemaname IN ('public', 'market_data') \gexec
SELECT format('ALTER SEQUENCE %I.%I OWNER TO %I', schemaname, sequencename, :'app_user')
FROM pg_sequences WHERE schemaname IN ('public', 'market_data') \gexec
SQL
