package pl.investassist.portfolio.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import pl.investassist.common.enums.Currency;
import pl.investassist.portfolio.enums.TransactionType;

@Entity
@Table(
    name = "transaction",
    indexes = {
      @Index(
          name = "idx_tx_port_inst_time",
          columnList = "portfolio_id, instrument_id, executed_at")
    })
public class Transaction {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "portfolio_id", nullable = false)
  private Portfolio portfolio;

  @Column(name = "instrument_id", nullable = false)
  private UUID instrumentId;

  @Enumerated(EnumType.STRING)
  @Column(name = "transaction_type", nullable = false)
  private TransactionType transactionType;

  @Column(precision = 38, scale = 8, nullable = false)
  private BigDecimal quantity = BigDecimal.ZERO;

  @Column(precision = 38, scale = 6, nullable = false)
  private BigDecimal price = BigDecimal.ZERO;

  @Column(precision = 38, scale = 6, nullable = false)
  private BigDecimal commission = BigDecimal.ZERO;

  @Enumerated(EnumType.STRING)
  @Column(name = "currency", nullable = false)
  private Currency currency;

  @Column(precision = 18, scale = 8, nullable = false)
  private BigDecimal exchangeRate = BigDecimal.ONE;

  @Column(precision = 38, scale = 4, nullable = false)
  private BigDecimal baseAmount;

  @Column(name = "exchange_rate_to_base", precision = 18, scale = 8)
  private BigDecimal exchangeRateToBase;

  @Column(name = "executed_at", nullable = false)
  private LocalDateTime executedAt;

  @Column(length = 50)
  private String seriesName;

  @Column(precision = 10, scale = 4)
  private BigDecimal bondRate;

  @Column(precision = 10, scale = 4)
  private BigDecimal bondMargin;

  private Integer termMonths;

  @Column(name = "withholding_tax_pct", precision = 5, scale = 2)
  private BigDecimal withholdingTaxPct;

  @Column(name = "fx_fee_pct", precision = 5, scale = 2)
  private BigDecimal fxFeePct;

  public Transaction() {}

  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public Portfolio getPortfolio() {
    return portfolio;
  }

  public void setPortfolio(Portfolio portfolio) {
    this.portfolio = portfolio;
  }

  public UUID getInstrumentId() {
    return instrumentId;
  }

  public void setInstrumentId(UUID instrumentId) {
    this.instrumentId = instrumentId;
  }

  public TransactionType getTransactionType() {
    return transactionType;
  }

  public void setTransactionType(TransactionType transactionType) {
    this.transactionType = transactionType;
  }

  public BigDecimal getQuantity() {
    return quantity;
  }

  public void setQuantity(BigDecimal quantity) {
    this.quantity = quantity;
  }

  public BigDecimal getPrice() {
    return price;
  }

  public void setPrice(BigDecimal price) {
    this.price = price;
  }

  public BigDecimal getCommission() {
    return commission;
  }

  public void setCommission(BigDecimal commission) {
    this.commission = commission;
  }

  public Currency getCurrency() {
    return currency;
  }

  public void setCurrency(Currency currency) {
    this.currency = currency;
  }

  public BigDecimal getExchangeRate() {
    return exchangeRate;
  }

  public void setExchangeRate(BigDecimal exchangeRate) {
    this.exchangeRate = exchangeRate;
  }

  public LocalDateTime getExecutedAt() {
    return executedAt;
  }

  public void setExecutedAt(LocalDateTime executedAt) {
    this.executedAt = executedAt;
  }

  public String getSeriesName() {
    return seriesName;
  }

  public void setSeriesName(String seriesName) {
    this.seriesName = seriesName;
  }

  public BigDecimal getBondRate() {
    return bondRate;
  }

  public void setBondRate(BigDecimal bondRate) {
    this.bondRate = bondRate;
  }

  public BigDecimal getBondMargin() {
    return bondMargin;
  }

  public void setBondMargin(BigDecimal bondMargin) {
    this.bondMargin = bondMargin;
  }

  public Integer getTermMonths() {
    return termMonths;
  }

  public void setTermMonths(Integer termMonths) {
    this.termMonths = termMonths;
  }

  public BigDecimal getBaseAmount() {
    return baseAmount;
  }

  public void setBaseAmount(BigDecimal baseAmount) {
    this.baseAmount = baseAmount;
  }

  public BigDecimal getExchangeRateToBase() {
    return exchangeRateToBase;
  }

  public void setExchangeRateToBase(BigDecimal exchangeRateToBase) {
    this.exchangeRateToBase = exchangeRateToBase;
  }

  public BigDecimal getWithholdingTaxPct() {
    return withholdingTaxPct;
  }

  public void setWithholdingTaxPct(BigDecimal withholdingTaxPct) {
    this.withholdingTaxPct = withholdingTaxPct;
  }

  public BigDecimal getFxFeePct() {
    return fxFeePct;
  }

  public void setFxFeePct(BigDecimal fxFeePct) {
    this.fxFeePct = fxFeePct;
  }
}
