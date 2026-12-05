import atexit
import bisect
from concurrent.futures import ThreadPoolExecutor, as_completed
import datetime
import logging
import math
import re
from typing import Any, Callable, Dict, List, Optional, TypeVar
from zoneinfo import ZoneInfo
import numpy as np
import requests
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

SYMBOL_PATTERN = r"^[A-Za-z0-9.\-^=_]{1,20}$"
CURRENCY_PATTERN = r"^[A-Za-z]{3}$"
_SYMBOL_RE = re.compile(SYMBOL_PATTERN)
_CURRENCY_RE = re.compile(CURRENCY_PATTERN)
WARSAW_TZ = ZoneInfo("Europe/Warsaw")

_shared_executor = ThreadPoolExecutor(max_workers=8, thread_name_prefix="mds-batch")
atexit.register(_shared_executor.shutdown, wait=False)

_K = TypeVar("_K")
_V = TypeVar("_V")


def warsaw_today() -> datetime.date:
    return datetime.datetime.now(WARSAW_TZ).date()


def finite_float(
    value: Any,
    default: Optional[float] = None,
    *,
    positive_only: bool = False,
) -> Optional[float]:
    if value is None or isinstance(value, bool):
        return default
    try:
        num = float(value)
    except (TypeError, ValueError):
        return default
    if not math.isfinite(num):
        return default
    if positive_only and num <= 0.0:
        return default
    return num


def run_batch(
    items: List[_K],
    fn: Callable[[_K], _V],
    *,
    error_label: Optional[str] = None,
    reraise: bool = False,
) -> Dict[_K, _V]:
    if not items:
        return {}
    if len(items) == 1:
        item = items[0]
        try:
            return {item: fn(item)}
        except Exception as e:
            if reraise:
                raise
            logging.warning(f"{error_label or 'Batch task'} failed for {item}: {e}")
            return {}

    results: Dict[_K, _V] = {}
    futures = {_shared_executor.submit(fn, item): item for item in items}
    for future in as_completed(futures):
        item = futures[future]
        try:
            results[item] = future.result()
        except Exception as e:
            if reraise:
                raise
            logging.warning(f"{error_label or 'Batch task'} failed for {item}: {e}")
    return results


def create_retry_session(pool_connections: int = 10, pool_maxsize: int = 20) -> requests.Session:
    session = requests.Session()
    adapter = HTTPAdapter(
        pool_connections=pool_connections,
        pool_maxsize=pool_maxsize,
        max_retries=Retry(total=2, backoff_factor=0.5),
    )
    session.mount("https://", adapter)
    session.mount("http://", adapter)
    return session


def normalize_symbol(raw: str) -> str:
    sym = (raw or "").strip().upper()
    if not _SYMBOL_RE.match(sym):
        raise ValueError(f"Invalid symbol format: {raw}")
    return sym


def normalize_symbol_list(values: List[str]) -> List[str]:
    cleaned: List[str] = []
    for raw in values:
        raw_stripped = (raw or "").strip()
        if not raw_stripped:
            continue
        cleaned.append(normalize_symbol(raw_stripped))
    return list(dict.fromkeys(cleaned))


def validate_currency_code(code: Optional[str]) -> Optional[str]:
    if not code:
        return None
    cleaned = str(code).strip().upper()
    return cleaned if _CURRENCY_RE.match(cleaned) else None


def resolve_fx_on_or_before(
    fx_dates: List[str],
    fx_rates: List[float],
    target_date: str,
) -> Optional[float]:
    idx = bisect.bisect_right(fx_dates, target_date) - 1
    return fx_rates[idx] if idx >= 0 else None


def nearest_psd(mat: np.ndarray, floor: float = 1e-8) -> np.ndarray:
    sym = 0.5 * (mat + mat.T)
    vals, vecs = np.linalg.eigh(sym)
    clipped = np.maximum(vals, floor)
    psd = (vecs * clipped) @ vecs.T
    return 0.5 * (psd + psd.T)
