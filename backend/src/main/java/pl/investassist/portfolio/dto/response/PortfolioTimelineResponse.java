package pl.investassist.portfolio.dto.response;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import pl.investassist.portfolio.valuation.TaxMode;
import pl.investassist.portfolio.valuation.Timeframe;

public record PortfolioTimelineResponse(
    UUID portfolioId,
    String baseCurrency,
    Timeframe timeframe,
    TaxMode taxMode,
    List<TimelinePointDto> points,
    List<ProfitContributorDto> contributors,
    @JsonIgnore boolean degraded
) {

  @JsonCreator
  public PortfolioTimelineResponse(
      UUID portfolioId,
      String baseCurrency,
      Timeframe timeframe,
      TaxMode taxMode,
      List<TimelinePointDto> points,
      List<ProfitContributorDto> contributors) {
    this(portfolioId, baseCurrency, timeframe, taxMode, points, contributors, false);
  }

  public record TimelinePointDto(
      LocalDate date,
      BigDecimal value,
      BigDecimal invested,
      BigDecimal netProfit,
      BigDecimal returnPct,
      List<ProfitContributorDto> contributors
  ) {}

  public record ProfitContributorDto(
      String id,
      String name,
      String symbol,
      String category,
      BigDecimal valuationBase,
      BigDecimal costBase,
      BigDecimal gainBase,
      BigDecimal returnContributionPct,
      BigDecimal sharePct,
      boolean isOther
  ) {}
}
