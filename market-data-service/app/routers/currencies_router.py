import datetime
from typing import Dict, List, Optional
from fastapi import APIRouter, HTTPException, Query
from pydantic import BaseModel, Field, model_validator
import logging
from app.services.fx_service import FxService
from app.services.inflation_service import InflationService
from app.services.market_utils import CURRENCY_PATTERN, warsaw_today
from app.services.yahoo_service import YahooService

router = APIRouter(prefix="/api/currencies", tags=["Currencies"])


class CurrencyPairItem(BaseModel):
    from_currency: str = Field(..., pattern=CURRENCY_PATTERN)
    to_currency: str = Field(..., pattern=CURRENCY_PATTERN)


class BatchFxHistoryRequest(BaseModel):
    pairs: List[CurrencyPairItem] = Field(default_factory=list, max_length=50)
    start_date: str = Field(..., pattern=r"^\d{4}-\d{2}-\d{2}$")
    end_date: Optional[str] = Field(None, pattern=r"^\d{4}-\d{2}-\d{2}$")

    @model_validator(mode="after")
    def validate_dates(self) -> "BatchFxHistoryRequest":
        today_d = warsaw_today()
        start_dt = datetime.date.fromisoformat(self.start_date)
        if start_dt > today_d:
            raise ValueError(f"Future FX start_date is not allowed: {self.start_date}")
        if self.end_date is not None:
            end_dt = datetime.date.fromisoformat(self.end_date)
            if end_dt > today_d:
                raise ValueError(f"Future FX end_date is not allowed: {self.end_date}")
            if end_dt < start_dt:
                raise ValueError("end_date must be greater than or equal to start_date")
        return self


@router.get("/rate")
def get_exchange_rate(
    from_currency: str = Query(..., pattern=CURRENCY_PATTERN),
    to_currency: str = Query(..., pattern=CURRENCY_PATTERN),
    date: Optional[str] = Query(None, pattern=r"^\d{4}-\d{2}-\d{2}$"),
):
    from_currency = from_currency.upper()
    to_currency = to_currency.upper()

    if from_currency == to_currency and date is None:
        return {"from": from_currency, "to": to_currency, "rate": 1.0}

    try:
        date_val = date if isinstance(date, str) else None
        rate = YahooService.get_exchange_rate(from_currency, to_currency, date_val)
        return {"from": from_currency, "to": to_currency, "rate": rate}
    except Exception as e:
        if isinstance(e, HTTPException):
            raise e
        logging.error(f"Error fetching exchange rate: {e}")
        raise HTTPException(status_code=502, detail="Upstream market provider failure")


@router.get("/nbp-tax-rate")
def get_nbp_tax_rate(
    from_currency: str = Query(..., pattern=CURRENCY_PATTERN),
    to_currency: str = Query(..., pattern=CURRENCY_PATTERN),
    date: str = Query(..., pattern=r"^\d{4}-\d{2}-\d{2}$"),
):
    try:
        return YahooService.get_nbp_tax_rate(from_currency, to_currency, date)
    except Exception as e:
        if isinstance(e, HTTPException):
            raise e
        logging.error(f"Error fetching NBP tax exchange rate: {e}")
        raise HTTPException(status_code=502, detail="Upstream NBP tax rate failure")


@router.get("/nbp-reference-rates")
def get_nbp_reference_rates():
    return InflationService.get_nbp_reference_rates()


@router.post("/history/batch")
def get_batch_fx_history(req: BatchFxHistoryRequest):
    return FxService.get_batch_history(
        [(item.from_currency, item.to_currency) for item in req.pairs],
        req.start_date,
        req.end_date,
    )
