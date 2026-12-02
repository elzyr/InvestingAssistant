package pl.investassist.instrument.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import pl.investassist.instrument.enums.AssetCategory;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.common.util.PaginationUtils;
import pl.investassist.instrument.dto.CreateInstrumentRequest;
import pl.investassist.instrument.dto.InstrumentResponse;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.instrument.repository.InstrumentRepository;
import pl.investassist.marketdata.model.ExternalInstrument;
import pl.investassist.marketdata.port.PriceDataPort;

@Service
public class InstrumentService {

  private static final Logger log = LoggerFactory.getLogger(InstrumentService.class);

  private final InstrumentRepository instrumentRepository;
  private final PriceDataPort priceDataPort;
  private final TransactionTemplate transactionTemplate;

  @Autowired
  public InstrumentService(
      InstrumentRepository instrumentRepository,
      PriceDataPort priceDataPort,
      PlatformTransactionManager transactionManager) {
    this.instrumentRepository = instrumentRepository;
    this.priceDataPort = priceDataPort;
    this.transactionTemplate = new TransactionTemplate(transactionManager);
  }

  @Transactional
  public InstrumentResponse createInstrument(CreateInstrumentRequest request) {
    String symbol = request.symbol().trim().toUpperCase(Locale.ROOT);
    if (instrumentRepository.findBySymbolIgnoreCase(symbol).isPresent()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Instrument with symbol " + symbol + " already exists");
    }
    Instrument instrument = request.toEntity();
    instrument.setSymbol(symbol);
    instrumentRepository.save(instrument);
    return InstrumentResponse.from(instrument);
  }

  @Transactional(readOnly = true)
  public InstrumentResponse getInstrument(UUID uuid) {
    return InstrumentResponse.from(
        instrumentRepository.findById(uuid).orElseThrow(() -> new ResourceNotFoundException("Instrument not found with UUID: " + uuid)));
  }

  @Transactional(readOnly = true)
  public List<InstrumentResponse> getInstruments(String search, InstrumentType type, Integer page, Integer size) {
    Pageable pageable = PaginationUtils.toBoundedPageable(page, size);
    String searchQuery = search != null ? search.trim() : "";
    return instrumentRepository.searchInstruments(type, searchQuery, pageable).stream().map(InstrumentResponse::from).toList();
  }

  @Transactional(readOnly = true)
  public List<InstrumentResponse> getInstrumentsByIds(List<UUID> ids) {
    if (ids.size() > PaginationUtils.MAX_PAGE_SIZE) {
      throw new IllegalArgumentException("At most " + PaginationUtils.MAX_PAGE_SIZE + " instrument ids are allowed");
    }
    return instrumentRepository.findAllById(ids).stream().map(InstrumentResponse::from).toList();
  }

  public List<InstrumentResponse> discoverInstruments(String search, InstrumentType type, Integer page, Integer size) {
    Pageable pageable = PaginationUtils.toBoundedPageable(page, size);
    String searchQuery = search != null ? search.trim() : "";

    if (searchQuery.length() < 2) {
      return instrumentRepository.searchInstruments(type, searchQuery, pageable).stream().map(InstrumentResponse::from).toList();
    }

    List<Instrument> dbInstruments = new ArrayList<>(instrumentRepository.searchInstruments(type, searchQuery, Pageable.unpaged()));
    Set<String> existingSymbols = new HashSet<>();
    for (Instrument inst : dbInstruments) {
      if (inst.getSymbol() != null) {
        existingSymbols.add(inst.getSymbol().toUpperCase(Locale.ROOT));
      }
    }

    try {
      List<InstrumentResponse> externalList = priceDataPort.searchInstruments(searchQuery).stream()
          .map(InstrumentService::toInstrumentResponse)
          .filter(Objects::nonNull)
          .toList();
      List<Instrument> savedNew = saveDiscoveredInstruments(externalList, type, existingSymbols);
      dbInstruments.addAll(savedNew);
    } catch (Exception e) {
      log.warn("External instrument discovery failed for query='{}': {}", searchQuery, e.getMessage());
    }

    List<InstrumentResponse> all = dbInstruments.stream().map(InstrumentResponse::from).toList();

    if (pageable.isPaged()) {
      int fromIndex = (int) Math.min(pageable.getOffset(), all.size());
      int toIndex = Math.min(fromIndex + pageable.getPageSize(), all.size());
      return all.subList(fromIndex, toIndex);
    }

    return all;
  }

  static InstrumentResponse toInstrumentResponse(ExternalInstrument external) {
    if (external.symbol() == null || external.symbol().isBlank()) {
      return null;
    }
    String symbol = external.symbol().trim().toUpperCase(Locale.ROOT);
    Currency currency = parseCurrency(external.currency(), symbol);
    InstrumentType parsedType = parseType(external.type(), symbol);
    if (currency == null || parsedType == null) {
      return null;
    }
    String name = external.name() != null && !external.name().isBlank() ? external.name() : symbol;
    AssetCategory category = AssetCategory.guess(symbol, name, parsedType, currency);
    return new InstrumentResponse(null, symbol, name, parsedType, currency, category);
  }

  private static Currency parseCurrency(String rawCurrency, String symbol) {
    String normalized = Currency.normalizeCode(rawCurrency, null);
    if (normalized == null) {
      return null;
    }
    try {
      return Currency.valueOf(normalized);
    } catch (IllegalArgumentException e) {
      log.warn("Skipping external instrument {} due to unsupported currency {}", symbol, rawCurrency);
      return null;
    }
  }

  private static InstrumentType parseType(String rawType, String symbol) {
    if (rawType == null || rawType.isBlank()) {
      return null;
    }
    try {
      return InstrumentType.valueOf(rawType.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      log.warn("Skipping external instrument {} due to unsupported type {}", symbol, rawType);
      return null;
    }
  }

  private List<Instrument> saveDiscoveredInstruments(
      List<InstrumentResponse> externalInstruments,
      InstrumentType type,
      Set<String> existingSymbols) {
    if (externalInstruments == null || externalInstruments.isEmpty()) {
      return List.of();
    }

    List<InstrumentResponse> uniqueInstruments = new ArrayList<>();
    Set<String> symbols = new LinkedHashSet<>();
    for (InstrumentResponse instrument : externalInstruments) {
      if (symbols.add(instrument.symbol())) {
        uniqueInstruments.add(instrument);
      }
    }

    List<Instrument> saved = transactionTemplate.execute(status -> saveAndFetch(uniqueInstruments, symbols));
    if (saved == null) {
      return List.of();
    }

    // The external search already decided relevance, so only the type filter applies
    return saved.stream()
        .filter(instrument -> instrument.getSymbol() != null && (type == null || instrument.getType() == type))
        .filter(instrument -> existingSymbols.add(instrument.getSymbol().toUpperCase(Locale.ROOT)))
        .toList();
  }

  private List<Instrument> saveAndFetch(List<InstrumentResponse> instruments, Set<String> symbols) {
    for (InstrumentResponse instrument : instruments) {
      String category = instrument.assetCategory() != null ? instrument.assetCategory().name() : null;
      instrumentRepository.upsertIgnore(
          UUID.randomUUID(),
          instrument.symbol(),
          instrument.name(),
          instrument.type().name(),
          instrument.currency().name(),
          category);
    }
    return instrumentRepository.findBySymbolInIgnoreCase(symbols);
  }
}
