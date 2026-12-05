import datetime
from typing import Any, Callable, Tuple

_MIGRATABLE_REAL_COLUMNS = {
    ("daily_price_history", "close_price"),
    ("etf_profile_metrics", "ter"),
    # trailing_pe, dividend_yield, beta are unused legacy columns, kept for existing DBs
    ("etf_profile_metrics", "trailing_pe"),
    ("etf_profile_metrics", "dividend_yield"),
    ("etf_profile_metrics", "beta"),
    ("macro_cpi", "rate"),
}


def _table_prefix(schema: str, is_postgres: bool) -> str:
    return f"{schema}." if is_postgres else ""


def _add_column(cursor: Any, schema: str, is_postgres: bool, table: str, column: str, column_type: str) -> None:
    if is_postgres:
        cursor.execute(f"ALTER TABLE {schema}.{table} ADD COLUMN IF NOT EXISTS {column} {column_type};")
        return
    cursor.execute(f"PRAGMA table_info({table});")
    if column not in {row[1] for row in cursor.fetchall()}:
        cursor.execute(f"ALTER TABLE {table} ADD COLUMN {column} {column_type};")


def _create_base_tables(cursor: Any, schema: str, is_postgres: bool) -> None:
    vol_type = "BIGINT" if is_postgres else "INTEGER"
    float_type = "DOUBLE PRECISION" if is_postgres else "REAL"
    prefix = _table_prefix(schema, is_postgres)
    cursor.execute(f"""
        CREATE TABLE IF NOT EXISTS {prefix}daily_price_history (
            symbol TEXT,
            date TEXT,
            close_price {float_type},
            currency TEXT,
            volume {vol_type},
            adj_close {float_type},
            PRIMARY KEY (symbol, date)
        );
    """)
    cursor.execute(f"""
        CREATE TABLE IF NOT EXISTS {prefix}etf_profile_metrics (
            symbol TEXT PRIMARY KEY,
            ter {float_type},
            trailing_pe {float_type},
            dividend_yield {float_type},
            beta {float_type},
            last_updated TEXT,
            history_checked_at TEXT
        );
    """)
    cursor.execute(f"""
        CREATE TABLE IF NOT EXISTS {prefix}macro_cpi (
            year INTEGER,
            month INTEGER,
            rate {float_type},
            rate_mm {float_type},
            source TEXT,
            PRIMARY KEY (year, month)
        );
    """)
    # Rows without adj_close hold dividend-adjusted closes and are ignored until refetched
    _add_column(cursor, schema, is_postgres, "daily_price_history", "adj_close", float_type)
    _add_column(cursor, schema, is_postgres, "etf_profile_metrics", "history_checked_at", "TEXT")
    _add_column(cursor, schema, is_postgres, "macro_cpi", "rate_mm", float_type)


def _widen_real_columns(cursor: Any, schema: str, is_postgres: bool) -> None:
    if not is_postgres:
        return
    cursor.execute(
        "SELECT table_name, column_name FROM information_schema.columns WHERE table_schema = %s AND data_type = 'real'",
        (schema,),
    )
    for table_name, column_name in cursor.fetchall() or ():
        if (table_name, column_name) in _MIGRATABLE_REAL_COLUMNS:
            cursor.execute(
                f"ALTER TABLE {schema}.{table_name} ALTER COLUMN {column_name} TYPE DOUBLE PRECISION"
            )


MIGRATIONS: Tuple[Tuple[int, Callable[[Any, str, bool], None]], ...] = (
    (1, _create_base_tables),
    (2, _widen_real_columns),
)


def apply_migrations(cursor: Any, schema: str, is_postgres: bool) -> None:
    if is_postgres:
        # Held until commit, so parallel instances migrate one after another
        cursor.execute("SELECT pg_advisory_xact_lock(hashtext('market_data_schema_migrations'))")
        # CREATE SCHEMA needs a database privilege even when the schema already exists
        cursor.execute("SELECT 1 FROM pg_namespace WHERE nspname = %s", (schema,))
        if not cursor.fetchone():
            cursor.execute(f"CREATE SCHEMA IF NOT EXISTS {schema};")
    versions_table = f"{_table_prefix(schema, is_postgres)}schema_migrations"
    cursor.execute(
        f"CREATE TABLE IF NOT EXISTS {versions_table} (version INTEGER PRIMARY KEY, applied_at TEXT NOT NULL)"
    )
    cursor.execute(f"SELECT version FROM {versions_table}")
    applied = {row[0] for row in cursor.fetchall() or ()}
    placeholder = "%s" if is_postgres else "?"
    for version, migrate in MIGRATIONS:
        if version in applied:
            continue
        migrate(cursor, schema, is_postgres)
        applied_at = datetime.datetime.now(datetime.timezone.utc).isoformat()
        cursor.execute(
            f"INSERT INTO {versions_table} (version, applied_at) VALUES ({placeholder}, {placeholder})",
            (version, applied_at),
        )
