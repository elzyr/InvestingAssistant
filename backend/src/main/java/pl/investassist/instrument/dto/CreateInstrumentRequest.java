package pl.investassist.instrument.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import pl.investassist.instrument.enums.AssetCategory;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.instrument.entity.Instrument;

public record CreateInstrumentRequest(
    @NotBlank @Size(max = 50) String symbol,
    @NotBlank @Size(max = 255) String name,
    @NotNull InstrumentType type,
    @NotNull Currency currency,
    AssetCategory assetCategory) {

  public CreateInstrumentRequest(
      String symbol,
      String name,
      InstrumentType type,
      Currency currency) {
    this(symbol, name, type, currency, null);
  }

  public Instrument toEntity() {
    Instrument instrument = new Instrument();
    instrument.setSymbol(symbol);
    instrument.setName(name);
    instrument.setType(type);
    instrument.setCurrency(currency);
    instrument.setAssetCategory(assetCategory);
    return instrument;
  }
}
