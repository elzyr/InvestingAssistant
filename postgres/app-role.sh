#!/bin/sh
# Idempotent: gives each service its own role and schema
set -eu

if [ "$APP_DB_USER" = "$PGUSER" ] || [ "$MARKET_DATA_DB_USER" = "$PGUSER" ] \
  || [ "$APP_DB_USER" = "$MARKET_DATA_DB_USER" ]; then
  echo "DB_USER (the superuser), APP_DB_USER and MARKET_DATA_DB_USER must all differ" >&2
  exit 1
fi

psql -v ON_ERROR_STOP=1 -v app_user="$APP_DB_USER" -v app_password="$APP_DB_PASSWORD" \
  -v market_user="$MARKET_DATA_DB_USER" -v market_password="$MARKET_DATA_DB_PASSWORD" \
  -v db="$PGDATABASE" <<'SQL'
SELECT format('CREATE ROLE %I', role_name)
FROM unnest(ARRAY[:'app_user', :'market_user']) AS role_name
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = role_name) \gexec
ALTER ROLE :"app_user" WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'app_password';
ALTER ROLE :"market_user" WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'market_password';
-- A database owner could get around the schema restrictions
ALTER DATABASE :"db" OWNER TO CURRENT_USER;
GRANT CONNECT, TEMP ON DATABASE :"db" TO :"app_user", :"market_user";
CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA public;
CREATE SCHEMA IF NOT EXISTS market_data;
SELECT format('ALTER SCHEMA %I OWNER TO %I', nspname,
  CASE nspname WHEN 'public' THEN :'app_user' ELSE :'market_user' END)
FROM pg_namespace WHERE nspname IN ('public', 'market_data') \gexec
SELECT format('ALTER TABLE %I.%I OWNER TO %I', schemaname, tablename,
  CASE schemaname WHEN 'public' THEN :'app_user' ELSE :'market_user' END)
FROM pg_tables WHERE schemaname IN ('public', 'market_data') \gexec
SELECT format('ALTER VIEW %I.%I OWNER TO %I', schemaname, viewname,
  CASE schemaname WHEN 'public' THEN :'app_user' ELSE :'market_user' END)
FROM pg_views WHERE schemaname IN ('public', 'market_data') \gexec
SELECT format('ALTER SEQUENCE %I.%I OWNER TO %I', schemaname, sequencename,
  CASE schemaname WHEN 'public' THEN :'app_user' ELSE :'market_user' END)
FROM pg_sequences WHERE schemaname IN ('public', 'market_data') \gexec
REVOKE ALL ON SCHEMA public FROM PUBLIC, :"market_user";
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM :"market_user";
REVOKE ALL ON SCHEMA market_data FROM PUBLIC, :"app_user";
REVOKE ALL ON ALL TABLES IN SCHEMA market_data FROM :"app_user";
-- Flyway V2 looks up a table in this schema
GRANT USAGE ON SCHEMA market_data TO :"app_user";
SQL
