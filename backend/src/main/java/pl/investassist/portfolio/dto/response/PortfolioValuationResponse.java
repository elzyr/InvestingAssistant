package pl.investassist.portfolio.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import pl.investassist.portfolio.valuation.TaxMode;

public record PortfolioValuationResponse(
    UUID portfolioId,
    String baseCurrency,
    TaxMode taxMode,
    ValuationSummaryDto summary,
    List<ValuationPositionDto> positions
) {

  @JsonIgnore
  public boolean isDegraded() {
    return positions != null
        && positions.stream().anyMatch(
            p -> p.isPriceUnavailable() || p.isPriceStale() || p.isCpiUnavailable());
  }

  public record ValuationSummaryDto(
      BigDecimal totalValue,
      BigDecimal totalInvested,
      BigDecimal netProfit,
      BigDecimal netProfitPct,
      BigDecimal grossProfit,
      BigDecimal taxPaid,
      BigDecimal dailyChange,
      BigDecimal dailyChangePct,
      BigDecimal xirrPct,
      BigDecimal realProfitAmount,
      BigDecimal realReturnPct,
      BigDecimal realXirrPct,
      int positionsCount
  ) {}

  public record ValuationPositionDto(
      String id,
      UUID instrumentId,
      String symbol,
      String name,
      String category,
      String categoryCode,
      String quoteCurrency,
      BigDecimal quantity,
      BigDecimal currentPriceNative,
      BigDecimal valueBase,
      BigDecimal investedBase,
      BigDecimal profitBase,
      BigDecimal profitPct,
      BigDecimal dailyChangePct,
      BigDecimal allocationPct,
      BigDecimal xirrPct,
      String bondFamily,
      BigDecimal bondRate,
      BigDecimal bondRateMin,
      BigDecimal bondRateMax,
      BigDecimal bondMargin,
      boolean isPriceUnavailable,
      boolean isPriceStale,
      boolean isCpiUnavailable,
      SubPositionsType subPositionsType,
      FxDecompositionDto fxDecomposition,
      List<ValuationSubPositionDto> subPositions
  ) {}

  public record ValuationSubPositionDto(
      String id,
      UUID transactionId,
      String label,
      LocalDate date,
      BigDecimal quantity,
      BigDecimal txPrice,
      String txCurrency,
      BigDecimal sharePercent,
      BigDecimal investedBase,
      BigDecimal valueBase,
      BigDecimal profitBase,
      BigDecimal profitPct,
      BigDecimal xirrPct,
      BigDecimal currentPriceNative,
      BigDecimal bondRate,
      BigDecimal bondMargin,
      FxDecompositionDto fxDecomposition
  ) {}

  public record FxDecompositionDto(
      String quoteCurrency,
      String baseCurrency,
      BigDecimal marketReturnPct,
      BigDecimal fxReturnPct
  ) {}
}
