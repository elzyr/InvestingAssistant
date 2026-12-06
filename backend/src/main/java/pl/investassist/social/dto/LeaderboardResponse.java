package pl.investassist.social.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import pl.investassist.portfolio.valuation.Timeframe;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.annotation.JsonSerialize;

public record LeaderboardResponse(
    @JsonSerialize(using = TimeframeCodeSerializer.class) Timeframe timeframe,
    String targetCurrency,
    LocalDate snapshotDate,
    UUID mySelectedPortfolioId,
    List<LeaderboardEntryDto> entries) {

  static class TimeframeCodeSerializer extends ValueSerializer<Timeframe> {
    @Override
    public void serialize(Timeframe value, JsonGenerator gen, SerializationContext ctxt) {
      if (value == null) {
        gen.writeNull();
      } else {
        gen.writeString(value.code());
      }
    }
  }
}
