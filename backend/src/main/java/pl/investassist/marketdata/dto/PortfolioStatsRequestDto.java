package pl.investassist.marketdata.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

public record PortfolioStatsRequestDto(
    @NotNull @Size(max = 500) List<@NotNull @Valid Holding> holdings,
    @NotNull @Pattern(regexp = "^[A-Za-z]{3}$") String baseCurrency) {

  public static final String SYMBOL_REGEX = "^[A-Za-z0-9.\\-^=_]{1,20}$";

  public record Holding(
      @NotNull @Pattern(regexp = SYMBOL_REGEX) String symbol,
      @PositiveOrZero BigDecimal weight,
      @PositiveOrZero BigDecimal value) {}
}
