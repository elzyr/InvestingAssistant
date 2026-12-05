package pl.investassist.marketdata.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record ProjectionResponse(
    List<ProjectionPointDto> points,
    List<String> proxyWarnings,
    ProjectionSummaryDto summary,
    ProjectionInputsDto inputs,
    EtfStatsDto etfStats,
    @JsonIgnore boolean degraded) {

  @JsonCreator
  public ProjectionResponse(
      List<ProjectionPointDto> points,
      List<String> proxyWarnings,
      ProjectionSummaryDto summary,
      ProjectionInputsDto inputs,
      EtfStatsDto etfStats) {
    this(points, proxyWarnings, summary, inputs, etfStats, false);
  }

  public ProjectionResponse withProxyWarnings(List<String> warnings) {
    return new ProjectionResponse(points, warnings, summary, inputs, etfStats, degraded);
  }

  public ProjectionResponse withInputs(ProjectionInputsDto newInputs, EtfStatsDto newEtfStats) {
    return new ProjectionResponse(points, proxyWarnings, summary, newInputs, newEtfStats, degraded);
  }

  public ProjectionResponse asDegraded() {
    return new ProjectionResponse(points, proxyWarnings, summary, inputs, etfStats, true);
  }

  public record ProjectionInputsDto(
      BigDecimal monthlyDca, double dcaEquityShare, BigDecimal etfReturnPct) {}

  public record EtfStatsDto(BigDecimal returnPct, BigDecimal terPct, BigDecimal volatilityPct) {}

  public record ProjectionPointDto(
      int monthOffset,
      LocalDate date,
      BigDecimal p10,
      BigDecimal p50,
      BigDecimal p90,
      BigDecimal invested) {}

  public record ProjectionSummaryDto(
      BigDecimal terminalP10,
      BigDecimal terminalP50,
      BigDecimal terminalP90,
      BigDecimal totalInvested,
      Integer goalProbability) {}
}
