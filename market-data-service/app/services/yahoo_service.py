import logging
import math
from datetime import datetime
from typing import Dict, List, Optional
import numpy as np
import pandas as pd
import yfinance as yf
from fastapi import HTTPException
from app.services.cache_service import cache_service
from app.services.market_utils import WARSAW_TZ, finite_float

SUFFIX_MAP = {
    ".WA": "PLN",
    ".DE": "EUR",
    ".F": "EUR",
    ".PA": "EUR",
    ".AS": "EUR",
    ".MC": "EUR",
    ".MI": "EUR",
    ".SW": "CHF",
}

EXCHANGE_MAP = {
    "NMS": "USD",
    "NYQ": "USD",
    "NGM": "USD",
    "PCX": "USD",
    "BTS": "USD",
    "BATS": "USD",
    "ASE": "USD",
    "NAS": "USD",
    "PNK": "USD",
    "GER": "EUR",
    "FRA": "EUR",
    "STU": "EUR",
    "XETRA": "EUR",
    "PAR": "EUR",
    "AMS": "EUR",
    "WSE": "PLN",
    "WAR": "PLN",
}

SUPPORTED_SEARCH_CURRENCIES = {"USD", "EUR", "PLN", "GBP", "CHF"}


def infer_base_currency(symbol: str) -> Optional[str]:
    sym_upper = (symbol or "").upper()
    for suffix, currency in SUFFIX_MAP.items():
        if sym_upper.endswith(suffix):
            return currency
    return None


def normalize_currency_code(raw_currency: Optional[str]) -> Optional[str]:
    raw = (raw_currency or "").strip()
    if not raw:
        return None
    if raw == "GBp" or raw.upper() == "GBX":
        return "GBP"
    return raw.upper()


def normalize_quote_currency(raw_currency: Optional[str], symbol: str) -> tuple[str, float]:
    raw = (raw_currency or "").strip()
    if raw == "GBp" or raw.upper() == "GBX":
        return "GBP", 0.01
    if raw:
        return raw.upper(), 1.0
    inferred = infer_base_currency(symbol)
    if inferred:
        return inferred, 1.0
    raise HTTPException(status_code=503, detail=f"Instrument currency unavailable for {symbol}")


def extract_date_col(df: pd.DataFrame) -> str:
    if "Date" in df.columns:
        return "Date"
    if "Datetime" in df.columns:
        return "Datetime"
    return df.columns[0]


def _is_intraday_interval(interval: str) -> bool:
    return (interval or "").endswith(("m", "h"))


def safe_fast_info(stock) -> object:
    try:
        return getattr(stock, "fast_info", None)
    except Exception:
        return None


def read_fast_info_field(info: object, key: str):
    if info is None:
        return None
    try:
        if isinstance(info, dict):
            return info.get(key)
        return getattr(info, key, None)
    except Exception:
        return None


def download_clean_history(
    stock,
    *,
    period: Optional[str] = None,
    interval: Optional[str] = None,
    start: Optional[str] = None,
    end: Optional[str] = None,
    reset_index: bool = False,
) -> pd.DataFrame:
    # Close stays split-adjusted only; dividends are booked as transactions
    kwargs: dict = {"auto_adjust": False}
    if start is not None:
        kwargs["start"] = start
        if end is not None:
            kwargs["end"] = end
    elif period is not None:
        kwargs["period"] = period
    if interval is not None:
        kwargs["interval"] = interval

    hist = stock.history(**kwargs)
    if hist is None or hist.empty or "Close" not in hist.columns:
        return pd.DataFrame()
    clean = hist.dropna(subset=["Close"])
    clean = clean[np.isfinite(clean["Close"])]
    if reset_index and not clean.empty:
        clean = clean.reset_index()
    return clean


def previous_session_close(stock) -> tuple[Optional[float], Optional[str]]:
    # fast_info.previous_close comes from hourly bars, which miss the closing auction
    try:
        hist = download_clean_history(stock, period="5d")
        if not hist.empty:
            today = datetime.now(WARSAW_TZ).date()
            hist = hist[(hist["Close"] > 0) & (hist.index.date < today)]
        if hist.empty:
            return None, None
        return float(hist["Close"].iloc[-1]), hist.index[-1].strftime("%Y-%m-%d")
    except Exception as e:
        logging.warning(f"Daily previous close unavailable: {e}")
        return None, None


class YahooService:
    @staticmethod
    def get_current_price(symbol: str) -> dict:
        try:
            stock = yf.Ticker(symbol)
            info = safe_fast_info(stock)

            price = finite_float(read_fast_info_field(info, "last_price"), positive_only=True)
            prev_close, prev_close_date = previous_session_close(stock)
            if prev_close is None:
                prev_close = finite_float(read_fast_info_field(info, "previous_close"), positive_only=True)

            if price is None or prev_close is None:
                hist = download_clean_history(stock, period="5d")
                if not hist.empty:
                    hist = hist[hist["Close"] > 0]
                if hist.empty:
                    raise HTTPException(status_code=404, detail=f"Symbol {symbol} not found")
                if price is None:
                    price = float(hist["Close"].iloc[-1])
                if prev_close is None:
                    prev_close = float(hist["Close"].iloc[-2]) if len(hist) >= 2 else float(price)

            base_currency, price_scale = normalize_quote_currency(read_fast_info_field(info, "currency"), symbol)
            price = float(price * price_scale)
            prev_close = float(prev_close * price_scale)
            change = float(price - prev_close)
            change_percent = float((change / prev_close) * 100) if prev_close else 0.0

            return {
                "price": round(price, 4),
                "previousClose": round(prev_close, 4),
                "previousCloseDate": prev_close_date,
                "change": round(change, 4),
                "changePercent": round(change_percent, 2),
                "currency": base_currency,
            }
        except HTTPException:
            raise
        except Exception as e:
            logging.error(f"Error fetching data: {e}")
            raise HTTPException(status_code=502, detail="Upstream market provider failure")

    @staticmethod
    def get_historical_data(
        symbol: str,
        period: str = "1mo",
        interval: str = "1d",
        start_date: Optional[str] = None,
    ) -> dict:
        try:
            stock = yf.Ticker(symbol)
            hist = download_clean_history(
                stock,
                period=period,
                interval=interval,
                start=start_date,
                reset_index=True,
            )
            if hist.empty:
                raise HTTPException(status_code=404, detail=f"No historical data for symbol {symbol}")

            info = safe_fast_info(stock)
            base_currency, price_scale = normalize_quote_currency(read_fast_info_field(info, "currency"), symbol)

            date_col = extract_date_col(hist)
            dates = hist[date_col]
            intraday = _is_intraday_interval(interval)
            date_fmt = "%Y-%m-%dT%H:%M:%S" if intraday else "%Y-%m-%d"
            if hasattr(dates, "dt") and hasattr(dates.dt, "strftime"):
                hist["date"] = dates.dt.strftime(date_fmt)
            else:
                hist["date"] = dates.astype(str).str[:19] if intraday else dates.astype(str).str[:10]

            close_series = (hist["Close"] * price_scale).round(4).astype(float)
            hist["close"] = close_series
            for out_col, src_col in (("open", "Open"), ("high", "High"), ("low", "Low")):
                if src_col in hist.columns:
                    col_vals = (hist[src_col] * price_scale).round(4).to_numpy(dtype=np.float64)
                    hist[out_col] = [float(v) if np.isfinite(v) else None for v in col_vals]
                else:
                    hist[out_col] = None

            if "Volume" in hist.columns:
                vol_vals = pd.to_numeric(hist["Volume"], errors="coerce")
                hist["volume"] = vol_vals.replace([np.inf, -np.inf], np.nan).fillna(0).astype(int)
            else:
                hist["volume"] = 0

            adj_source = "Adj Close" if "Adj Close" in hist.columns else "Close"
            hist["adjClose"] = (hist[adj_source] * price_scale).round(4).astype(float)

            data = hist[["date", "open", "high", "low", "close", "adjClose", "volume"]].to_dict("records")
            for row in data:
                for ohlc_key in ("open", "high", "low"):
                    val = row.get(ohlc_key)
                    if val is not None and isinstance(val, float) and not math.isfinite(val):
                        row[ohlc_key] = None
            return {"history": data, "currency": base_currency}
        except HTTPException:
            raise
        except Exception as e:
            logging.error(f"Error fetching historical data: {e}")
            raise HTTPException(status_code=502, detail="Upstream market provider failure")

    @staticmethod
    def search_instruments(query: str) -> list[dict]:
        clean_q = (query or "").strip()
        if not clean_q:
            return []
        cache_key = f"search:{clean_q.upper()}"
        cache_ttl = 0

        def _build() -> List[Dict[str, str]]:
            nonlocal cache_ttl

            try:
                search_obj = yf.Search(clean_q)
                quotes = getattr(search_obj, "quotes", []) or []
            except Exception as e:
                logging.warning(f"Yahoo search failed for query '{clean_q}': {e}")
                cache_ttl = 0
                return []

            results = []
            seen = set()
            for item in quotes:
                if not isinstance(item, dict):
                    continue
                symbol = (item.get("symbol") or "").strip()
                if not symbol or symbol in seen:
                    continue
                qtype = (item.get("quoteType") or "").upper()
                if qtype not in ("EQUITY", "ETF"):
                    continue
                mapped_type = "STOCK" if qtype == "EQUITY" else "ETF"

                currency = normalize_currency_code(item.get("currency")) or infer_base_currency(symbol)
                if not currency:
                    currency = EXCHANGE_MAP.get((item.get("exchange") or "").upper())

                if currency not in SUPPORTED_SEARCH_CURRENCIES:
                    continue

                seen.add(symbol)
                name = item.get("shortname") or item.get("longname") or symbol
                results.append({
                    "symbol": symbol,
                    "name": name,
                    "type": mapped_type,
                    "currency": currency,
                })

            cache_ttl = 3600 if results else 300
            return results

        return cache_service.get_or_set(
            cache_key,
            _build,
            ttl=lambda _: cache_ttl,
            validator=lambda c: isinstance(c, list),
        )
