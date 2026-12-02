package pl.investassist.marketdata.client;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import pl.investassist.marketdata.dto.PortfolioStatsRequestDto;
import pl.investassist.marketdata.dto.PortfolioStatsResponseDto;
import pl.investassist.marketdata.dto.ProjectionResponse;
import pl.investassist.marketdata.model.InflationSnapshot;
import pl.investassist.marketdata.model.MonteCarloRequest;
import pl.investassist.marketdata.port.MarketAnalyticsPort;

@Component
public class MarketAnalyticsClient implements MarketAnalyticsPort {

  private final MarketDataHttpClient http;

  public MarketAnalyticsClient(MarketDataHttpClient http) {
    this.http = http;
  }

  @Override
  public PortfolioStatsResponseDto getPortfolioStats(PortfolioStatsRequestDto request) {
    return http.postLong(
        "/api/market/analytics/portfolio-stats",
        request,
        PortfolioStatsResponseDto.class,
        "Portfolio statistics");
  }

  @Override
  public InflationSnapshot getInflation() {
    RawInflationDto dto = http.getLong("/api/market/inflation", RawInflationDto.class, "Inflation fetch");
    Map<Integer, Map<Integer, BigDecimal>> byYear = new HashMap<>();
    if (dto != null && dto.monthly() != null) {
      for (RawMonthlyCpiDto row : dto.monthly()) {
        if (row != null && row.rate() != null) {
          byYear.computeIfAbsent(row.year(), ignored -> new HashMap<>()).put(row.month(), row.rate());
        }
      }
    }
    return new InflationSnapshot(dto != null ? dto.currentCpi() : null, byYear);
  }

  @Override
  public ProjectionResponse runMonteCarlo(MonteCarloRequest request) {
    return http.postLong(
        "/api/market/analytics/monte-carlo",
        request,
        ProjectionResponse.class,
        "Monte Carlo projection");
  }

  private record RawInflationDto(BigDecimal currentCpi, List<RawMonthlyCpiDto> monthly) {}

  private record RawMonthlyCpiDto(int year, int month, BigDecimal rate) {}
}
