package pl.investassist.marketdata.controller;

import jakarta.validation.constraints.Pattern;
import java.util.Locale;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.investassist.marketdata.dto.MarketQuoteResponse;
import pl.investassist.marketdata.dto.PortfolioStatsRequestDto;
import pl.investassist.marketdata.port.PriceDataPort;

@Validated
@RestController
@RequestMapping("/api/market")
public class MarketController {

  private final PriceDataPort priceDataPort;

  public MarketController(PriceDataPort priceDataPort) {
    this.priceDataPort = priceDataPort;
  }

  @GetMapping("/prices/{symbol}")
  public MarketQuoteResponse getQuote(@PathVariable("symbol") @Pattern(regexp = PortfolioStatsRequestDto.SYMBOL_REGEX) String symbol) {
    return priceDataPort.getQuote(symbol.toUpperCase(Locale.ROOT));
  }
}
