package pl.investassist.portfolio.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.instrument.enums.AssetCategory;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;
import pl.investassist.portfolio.validation.WarsawNotFuture;

public record PortfolioTransferDto(
    @NotNull @Min(1) @Max(1) Integer version,
    @NotNull @Valid PortfolioData portfolio,
    @Size(max = 1000) @Valid List<InstrumentData> instruments,
    @NotNull @Size(max = 10000) @Valid List<TransactionData> transactions) {

  public record PortfolioData(
      @NotBlank @Size(max = 255) String name,
      @Size(max = 255) String description,
      @NotNull Currency baseCurrency) {

    public static PortfolioData from(Portfolio entity) {
      return new PortfolioData(entity.getName(), entity.getDescription(), entity.getBaseCurrency());
    }
  }

  public record InstrumentData(
      @NotBlank @Size(max = 50) String symbol,
      @NotBlank @Size(max = 255) String name,
      @NotNull InstrumentType type,
      @NotNull Currency currency,
      AssetCategory assetCategory) {

    public static InstrumentData from(Instrument entity) {
      return new InstrumentData(
          entity.getSymbol(),
          entity.getName(),
          entity.getType(),
          entity.getCurrency(),
          entity.getAssetCategory());
    }
  }

  public record TransactionData(
      @NotBlank @Size(max = 50) String instrumentSymbol,
      @NotNull TransactionType transactionType,
      @NotNull @Positive @Digits(integer = 30, fraction = 8) BigDecimal quantity,
      @NotNull @Positive @Digits(integer = 30, fraction = 6) BigDecimal price,
      @NotNull @PositiveOrZero @Digits(integer = 30, fraction = 6) BigDecimal commission,
      @NotNull Currency currency,
      @Positive @Digits(integer = 10, fraction = 8) BigDecimal exchangeRate,
      @PositiveOrZero @Digits(integer = 34, fraction = 4) BigDecimal baseAmount,
      @Positive @Digits(integer = 10, fraction = 8) BigDecimal exchangeRateToBase,
      @WarsawNotFuture LocalDateTime executedAt,
      @Size(max = 50) String seriesName,
      @PositiveOrZero @Digits(integer = 6, fraction = 4) BigDecimal bondRate,
      @PositiveOrZero @Digits(integer = 6, fraction = 4) BigDecimal bondMargin,
      @Positive Integer termMonths,
      @DecimalMin("0.00") @DecimalMax("100.00") @Digits(integer = 3, fraction = 2) BigDecimal withholdingTaxPct,
      @DecimalMin("0.00") @DecimalMax("100.00") @Digits(integer = 3, fraction = 2) BigDecimal fxFeePct) {

    public static TransactionData from(Transaction tx, String symbol) {
      return new TransactionData(
          symbol,
          tx.getTransactionType(),
          tx.getQuantity(),
          tx.getPrice(),
          tx.getCommission(),
          tx.getCurrency(),
          tx.getExchangeRate(),
          tx.getBaseAmount(),
          tx.getExchangeRateToBase(),
          tx.getExecutedAt(),
          tx.getSeriesName(),
          tx.getBondRate(),
          tx.getBondMargin(),
          tx.getTermMonths(),
          tx.getWithholdingTaxPct(),
          tx.getFxFeePct());
    }
  }
}
