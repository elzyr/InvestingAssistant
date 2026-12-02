package pl.investassist.marketdata.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.Locale;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.investassist.marketdata.EquityHoldingsCapper;
import pl.investassist.marketdata.dto.MarketQuoteResponse;
import pl.investassist.marketdata.dto.PortfolioStatsRequestDto;
import pl.investassist.marketdata.dto.PortfolioStatsResponseDto;
import pl.investassist.marketdata.port.MarketAnalyticsPort;
import pl.investassist.marketdata.port.PriceDataPort;

@Validated
@RestController
@RequestMapping("/api/market")
public class MarketController {

  private final PriceDataPort priceDataPort;
  private final MarketAnalyticsPort marketAnalyticsPort;

  public MarketController(PriceDataPort priceDataPort, MarketAnalyticsPort marketAnalyticsPort) {
    this.priceDataPort = priceDataPort;
    this.marketAnalyticsPort = marketAnalyticsPort;
  }

  @GetMapping("/prices/{symbol}")
  public MarketQuoteResponse getQuote(@PathVariable("symbol") @Pattern(regexp = PortfolioStatsRequestDto.SYMBOL_REGEX) String symbol) {
    return priceDataPort.getQuote(symbol.toUpperCase(Locale.ROOT));
  }

  @PostMapping("/analytics/portfolio-stats")
  public PortfolioStatsResponseDto getPortfolioStats(@Valid @RequestBody PortfolioStatsRequestDto request) {
    List<PortfolioStatsRequestDto.Holding> holdings = EquityHoldingsCapper.cap(request.holdings());
    return marketAnalyticsPort.getPortfolioStats(
        new PortfolioStatsRequestDto(holdings, request.baseCurrency().toUpperCase(Locale.ROOT)));
  }
}
