from datetime import datetime, timedelta
import logging
from typing import Any, Dict, Iterable, List, Optional, Tuple
from fastapi import HTTPException
import pandas as pd
import yfinance as yf
from app.services.cache_service import cache_service
from app.services.market_utils import (
    create_retry_session,
    finite_float,
    run_batch,
    validate_currency_code,
    warsaw_today,
)
from app.services.yahoo_service import download_clean_history, read_fast_info_field, safe_fast_info

_session = create_retry_session(pool_connections=10, pool_maxsize=20)


def _extract_fx_rate_map(fx_hist: pd.DataFrame) -> Dict[str, float]:
    if fx_hist.empty:
        return {}
    fx_dates = fx_hist.index
    fx_date_strs = (
        fx_dates.strftime("%Y-%m-%d")
        if hasattr(fx_dates, "strftime")
        else fx_dates.astype(str).str[:10]
    )
    out: Dict[str, float] = {}
    for d, c in zip(fx_date_strs, fx_hist["Close"].values):
        rate = finite_float(c, positive_only=True)
        if rate is not None:
            out[str(d)] = rate
    return out


def _parse_iso_date(value: str) -> datetime:
    try:
        return datetime.strptime(value[:10], "%Y-%m-%d")
    except ValueError:
        raise HTTPException(status_code=400, detail=f"Invalid date format: {value}. Expected YYYY-MM-DD")


def _fetch_nbp_rate(from_cur: str, to_cur: str, clean_date: Optional[str] = None) -> tuple[Optional[float], Optional[str]]:
    if from_cur != "PLN" and to_cur != "PLN":
        return None, None
    foreign_code = to_cur if from_cur == "PLN" else from_cur
    try:
        if clean_date:
            target_dt = datetime.strptime(clean_date, "%Y-%m-%d")
            start_str = (target_dt - timedelta(days=14)).strftime("%Y-%m-%d")
            url = f"https://api.nbp.pl/api/exchangerates/rates/a/{foreign_code.lower()}/{start_str}/{clean_date}/?format=json"
        else:
            url = f"https://api.nbp.pl/api/exchangerates/rates/a/{foreign_code.lower()}/?format=json"
        resp = _session.get(url, timeout=5)
        if resp.status_code == 200:
            rates = resp.json().get("rates", [])
            if rates:
                latest = rates[-1]
                mid = finite_float(latest.get("mid"), positive_only=True)
                if mid is None:
                    return None, None
                eff_date = latest.get("effectiveDate")
                return float(1.0 / mid if from_cur == "PLN" else mid), str(eff_date)[:10] if eff_date else None
    except Exception as e:
        logging.warning(f"NBP rate fetch failed for {foreign_code} on {clean_date or 'spot'}: {e}")
    return None, None


def _fetch_strict_prior_nbp_in_pln(foreign_code: str, clean_date: str) -> tuple[float, str, str]:
    event_d = datetime.strptime(clean_date, "%Y-%m-%d").date()
    prev_end = (event_d - timedelta(days=1)).isoformat()
    prev_start = (event_d - timedelta(days=14)).isoformat()
    for table in ("a", "b"):
        url = (
            f"https://api.nbp.pl/api/exchangerates/rates/{table}/{foreign_code.lower()}/"
            f"{prev_start}/{prev_end}/?format=json"
        )
        try:
            resp = _session.get(url, timeout=5)
        except Exception as e:
            logging.warning(f"NBP table {table.upper()} tax-rate fetch failed for {foreign_code} before {clean_date}: {e}")
            continue
        if resp.status_code != 200:
            continue
        rates = resp.json().get("rates", []) or []
        valid = []
        for entry in rates:
            eff = str(entry.get("effectiveDate") or "")[:10]
            mid = finite_float(entry.get("mid"), positive_only=True)
            if eff and eff < clean_date and mid is not None:
                valid.append((eff, mid))
        if valid:
            valid.sort(key=lambda pair: pair[0])
            eff_date, mid = valid[-1]
            return float(mid), eff_date, table.upper()
    raise HTTPException(
        status_code=503,
        detail=f"NBP prior-day tax rate unavailable for {foreign_code} before {clean_date}",
    )


class FxService:
    @staticmethod
    def get_exchange_rate(from_currency: str, to_currency: str, date_str: Optional[str] = None) -> float:
        from_cur = validate_currency_code(from_currency)
        to_cur = validate_currency_code(to_currency)
        if not from_cur or not to_cur:
            raise HTTPException(status_code=400, detail="Currency code must be a 3-letter ISO code")

        today_d = warsaw_today()
        today_str = today_d.isoformat()

        clean_date = None
        if date_str:
            parsed_d = _parse_iso_date(date_str).date()
            if parsed_d > today_d:
                raise HTTPException(status_code=400, detail=f"Future FX date is not allowed: {parsed_d.isoformat()}")
            clean_date = parsed_d.isoformat()

        if from_cur == to_cur:
            return 1.0

        cache_key = f"rate:{from_cur}:{to_cur}:{clean_date}" if clean_date else f"rate:{from_cur}:{to_cur}"
        cache_ttl = 0

        def _build() -> Dict[str, float]:
            nonlocal cache_ttl

            rate, _nbp_effective_date = _fetch_nbp_rate(from_cur, to_cur, clean_date)
            is_spot_fallback = False

            if clean_date and rate is None:
                try:
                    ticker = f"{from_cur}{to_cur}=X"
                    target_dt = datetime.strptime(clean_date, "%Y-%m-%d")
                    end_dt = target_dt + timedelta(days=1)
                    start_dt = target_dt - timedelta(days=14)
                    hist = download_clean_history(
                        yf.Ticker(ticker),
                        start=start_dt.strftime("%Y-%m-%d"),
                        end=end_dt.strftime("%Y-%m-%d"),
                    )
                    if not hist.empty:
                        hist = hist[(hist.index.strftime("%Y-%m-%d") <= clean_date) & (hist["Close"] > 0)]
                        if not hist.empty:
                            rate = float(hist["Close"].iloc[-1])
                except Exception as e:
                    logging.warning(f"Yahoo historical FX rate fetch failed for {from_cur}->{to_cur} on {clean_date}: {e}")

            if rate is None:
                if clean_date and clean_date < today_str:
                    raise HTTPException(
                        status_code=503,
                        detail=f"Historical exchange rate {from_cur} to {to_cur} unavailable for {clean_date}",
                    )
                if clean_date:
                    is_spot_fallback = True
                ticker = f"{from_cur}{to_cur}=X"
                stock = yf.Ticker(ticker)
                info = safe_fast_info(stock)
                price = finite_float(read_fast_info_field(info, "last_price"), positive_only=True)
                if price is None:
                    hist = download_clean_history(stock, period="5d")
                    if not hist.empty:
                        hist = hist[hist["Close"] > 0]
                    if hist.empty:
                        raise HTTPException(status_code=404, detail=f"Exchange rate {from_currency} to {to_currency} not found")
                    rate = float(hist["Close"].iloc[-1])
                else:
                    rate = price

            if is_spot_fallback:
                cache_ttl = 0
            elif not clean_date:
                cache_ttl = 300
            elif clean_date < today_str:
                cache_ttl = 2592000
            else:
                cache_ttl = 900

            return {"rate": rate}

        cached_data = cache_service.get_or_set(
            cache_key,
            _build,
            ttl=lambda _: cache_ttl,
            validator=lambda c: isinstance(c, dict) and "rate" in c,
        )
        return float(cached_data["rate"])

    @staticmethod
    def get_nbp_tax_rate(from_currency: str, to_currency: str, event_date: str) -> Dict[str, Any]:
        from_cur = validate_currency_code(from_currency)
        to_cur = validate_currency_code(to_currency)
        if not from_cur or not to_cur:
            raise HTTPException(status_code=400, detail="Currency code must be a 3-letter ISO code")

        today_d = warsaw_today()
        event_d = _parse_iso_date(event_date).date()
        if event_d > today_d:
            raise HTTPException(status_code=400, detail=f"Future tax event date is not allowed: {event_d.isoformat()}")
        clean_date = event_d.isoformat()

        if from_cur == to_cur:
            return {
                "from": from_cur,
                "to": to_cur,
                "rate": 1.0,
                "effectiveDate": clean_date,
                "table": None,
                "source": "identity",
            }

        cache_key = f"nbp_tax:{from_cur}:{to_cur}:{clean_date}"
        cache_ttl = 2592000 if clean_date < today_d.isoformat() else 900

        def _build() -> Dict[str, Any]:
            if to_cur == "PLN":
                rate, eff_date, table = _fetch_strict_prior_nbp_in_pln(from_cur, clean_date)
            elif from_cur == "PLN":
                mid, eff_date, table = _fetch_strict_prior_nbp_in_pln(to_cur, clean_date)
                rate = float(1.0 / mid)
            else:
                mid_from, eff_from, tbl_from = _fetch_strict_prior_nbp_in_pln(from_cur, clean_date)
                mid_to, eff_to, tbl_to = _fetch_strict_prior_nbp_in_pln(to_cur, clean_date)
                rate = float(mid_from / mid_to)
                eff_date = min(eff_from, eff_to)
                table = f"{tbl_from}/{tbl_to}"
            return {
                "from": from_cur,
                "to": to_cur,
                "rate": rate,
                "effectiveDate": eff_date,
                "table": table,
                "source": "nbp",
            }

        return cache_service.get_or_set(
            cache_key,
            _build,
            ttl=lambda _: cache_ttl,
            validator=lambda c: isinstance(c, dict) and "rate" in c,
        )

    @staticmethod
    def get_historical_fx_rates(
        from_currency: str,
        to_currency: str,
        start_date: str,
        end_date: Optional[str] = None,
    ) -> Dict[str, float]:
        from_cur = validate_currency_code(from_currency)
        to_cur = validate_currency_code(to_currency)
        if not from_cur or not to_cur:
            raise HTTPException(status_code=400, detail="Currency code must be a 3-letter ISO code")
        today_d = warsaw_today()
        start_dt = _parse_iso_date(start_date)
        if start_dt.date() > today_d:
            raise HTTPException(status_code=400, detail=f"Future FX start_date is not allowed: {start_dt.date().isoformat()}")
        clean_start = start_dt.strftime("%Y-%m-%d")
        clean_end = ""
        end_bound = None
        if end_date:
            end_dt = _parse_iso_date(end_date)
            if end_dt.date() > today_d:
                raise HTTPException(status_code=400, detail=f"Future FX end_date is not allowed: {end_dt.date().isoformat()}")
            if end_dt < start_dt:
                raise HTTPException(status_code=400, detail="end_date must be greater than or equal to start_date")
            clean_end = end_dt.strftime("%Y-%m-%d")
            end_bound = (end_dt + timedelta(days=1)).strftime("%Y-%m-%d")
        if from_cur == to_cur:
            return {}

        padded_start = (start_dt - timedelta(days=10)).strftime("%Y-%m-%d")
        cache_key = f"fx_hist:{from_cur}:{to_cur}:{clean_start}:{clean_end}"

        def _build() -> Dict[str, float]:
            fx_ticker = f"{from_cur}{to_cur}=X"
            rates: Dict[str, float] = {}
            try:
                fx_hist = download_clean_history(
                    yf.Ticker(fx_ticker),
                    start=padded_start,
                    end=end_bound,
                    interval="1d",
                )
                rates = _extract_fx_rate_map(fx_hist)
            except Exception as e:
                logging.warning(f"Historical FX series fetch failed for {fx_ticker}: {e}")

            return rates

        cached = cache_service.get_or_set(
            cache_key,
            _build,
            ttl=lambda r: 3600 if r else None,
            validator=lambda c: isinstance(c, dict),
        )
        return {str(k): float(v) for k, v in cached.items()}

    @staticmethod
    def fetch_pair_history(
        from_cur: str,
        to_cur: str,
        start_date: str,
        end_date: Optional[str],
    ) -> dict:
        if from_cur == to_cur:
            return {"from": from_cur, "to": to_cur, "spotRate": 1.0, "rates": {}}

        spot = FxService.get_exchange_rate(from_cur, to_cur)
        rates = FxService.get_historical_fx_rates(from_cur, to_cur, start_date, end_date)
        return {
            "from": from_cur,
            "to": to_cur,
            "spotRate": spot,
            "rates": rates,
        }

    @staticmethod
    def get_batch_history(
        pairs: Iterable[Tuple[str, str]],
        start_date: str,
        end_date: Optional[str],
    ) -> Dict[str, dict]:
        seen: set[Tuple[str, str]] = set()
        unique_pairs: List[Tuple[str, str]] = []
        results: Dict[str, dict] = {}
        for from_cur, to_cur in pairs:
            pair = (from_cur.upper(), to_cur.upper())
            if pair in seen:
                continue
            seen.add(pair)
            if pair[0] == pair[1]:
                results[f"{pair[0]}:{pair[1]}"] = FxService.fetch_pair_history(*pair, start_date, end_date)
            else:
                unique_pairs.append(pair)

        if not unique_pairs:
            return results

        fetched = run_batch(
            unique_pairs,
            lambda pair: FxService.fetch_pair_history(pair[0], pair[1], start_date, end_date),
            error_label="Batch FX history",
        )
        for (fc, tc), val in fetched.items():
            results[f"{fc}:{tc}"] = val
        return results
