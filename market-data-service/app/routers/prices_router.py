import datetime
from typing import List, Optional
from pydantic import BaseModel, Field, field_validator
from fastapi import APIRouter, Path, Query
from app.services.market_utils import SYMBOL_PATTERN, normalize_symbol_list
from app.services.price_service import PriceService, ValidInterval, ValidPeriod
from app.services.yahoo_service import YahooService

router = APIRouter(prefix="/api/prices", tags=["Prices"])


class BatchPricesRequest(BaseModel):
    symbols: List[str] = Field(default_factory=list, max_length=100)

    @field_validator("symbols")
    @classmethod
    def validate_symbols(cls, values: List[str]) -> List[str]:
        return normalize_symbol_list(values)


class BatchHistoryRequest(BaseModel):
    symbols: List[str] = Field(default_factory=list, max_length=100)
    period: ValidPeriod = "1y"
    interval: ValidInterval = "1d"
    start_date: Optional[str] = Field(None, pattern=r"^\d{4}-\d{2}-\d{2}$")

    @field_validator("symbols")
    @classmethod
    def validate_symbols(cls, values: List[str]) -> List[str]:
        return normalize_symbol_list(values)

    @field_validator("start_date")
    @classmethod
    def validate_start_date(cls, value: Optional[str]) -> Optional[str]:
        if value is not None:
            datetime.date.fromisoformat(value)
        return value


@router.get("/search")
def search_instruments(query: str = Query(..., min_length=1, max_length=100)):
    return YahooService.search_instruments(query)


@router.post("/batch")
def get_batch_prices(req: BatchPricesRequest):
    return PriceService.get_batch_prices(req.symbols)


@router.get("/{symbol}")
def get_price(
    symbol: str = Path(..., pattern=SYMBOL_PATTERN, max_length=20),
):
    return PriceService.get_price(symbol)


@router.post("/history/batch")
def get_batch_history(req: BatchHistoryRequest):
    return PriceService.get_batch_history(req.symbols, req.period, req.interval, req.start_date)
