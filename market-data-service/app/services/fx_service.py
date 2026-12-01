from typing import Dict, Iterable, List, Optional, Tuple
from app.services.yahoo_service import YahooService, run_batch


class FxService:
    @staticmethod
    def fetch_pair_history(
        from_cur: str,
        to_cur: str,
        start_date: str,
        end_date: Optional[str],
    ) -> dict:
        if from_cur == to_cur:
            return {"from": from_cur, "to": to_cur, "spotRate": 1.0, "rates": {}}

        spot = YahooService.get_exchange_rate(from_cur, to_cur)
        rates = YahooService.get_historical_fx_rates(from_cur, to_cur, start_date, end_date)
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
