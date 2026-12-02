package pl.investassist.marketdata.port;

import pl.investassist.marketdata.dto.PortfolioStatsRequestDto;
import pl.investassist.marketdata.dto.PortfolioStatsResponseDto;
import pl.investassist.marketdata.dto.ProjectionResponse;
import pl.investassist.marketdata.model.InflationSnapshot;
import pl.investassist.marketdata.model.MonteCarloRequest;

public interface MarketAnalyticsPort {

  PortfolioStatsResponseDto getPortfolioStats(PortfolioStatsRequestDto request);

  InflationSnapshot getInflation();

  ProjectionResponse runMonteCarlo(MonteCarloRequest request);
}
