package pl.investassist.expense.service;

import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.enums.Role;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.enums.Currency;
import pl.investassist.expense.analytics.ExpenseAnalyticsEngine;
import pl.investassist.expense.classifier.ExpenseClassifier;
import pl.investassist.expense.classifier.MerchantNormalizer;
import pl.investassist.expense.classifier.PiiScrubber;
import pl.investassist.expense.dto.request.CommitTransactionItem;
import pl.investassist.expense.entity.ExpenseTransaction;
import pl.investassist.expense.enums.ClassificationSource;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;
import pl.investassist.expense.llm.ExpenseLlmPort;
import pl.investassist.expense.llm.LlmCategorySuggestion;
import pl.investassist.expense.llm.LlmClassificationContext;
import pl.investassist.expense.llm.LlmClassifyInput;
import pl.investassist.expense.parser.StatementIngestionService;
import pl.investassist.expense.parser.TransactionFingerprinter;
import pl.investassist.expense.repository.ExpenseMerchantRuleRepository;
import pl.investassist.expense.repository.ExpenseStatementRepository;
import pl.investassist.expense.repository.ExpenseTransactionRepository;
import pl.investassist.marketdata.port.MarketDataPort;

@ExtendWith(MockitoExtension.class)
abstract class ExpenseServiceTestSupport {

  @Mock
  UserRepository userRepository;
  @Mock
  ExpenseStatementRepository statementRepository;
  @Mock
  ExpenseTransactionRepository transactionRepository;
  @Mock
  ExpenseMerchantRuleRepository ruleRepository;

  StubMarketDataPort marketDataPort;
  StubLlmPort llmPort;
  ExpenseClassifier classifier;
  ExpenseStatementImportService importService;
  ExpenseTransactionService transactionService;
  ExpenseAnalyticsService analyticsService;
  ExpenseReclassificationService reclassificationService;
  UUID userId;

  @BeforeEach
  void setUp() {
    userId = UUID.randomUUID();
    marketDataPort = new StubMarketDataPort();
    llmPort = new StubLlmPort();

    TransactionFingerprinter fingerprinter = new TransactionFingerprinter();
    PiiScrubber piiScrubber = new PiiScrubber();
    MerchantNormalizer normalizer = new MerchantNormalizer();
    classifier = new ExpenseClassifier(normalizer, piiScrubber, llmPort);
    StatementIngestionService ingestionService = new StatementIngestionService();
    ExpenseAnalyticsEngine analyticsEngine = new ExpenseAnalyticsEngine();

    importService = new ExpenseStatementImportService(
        userRepository,
        statementRepository,
        transactionRepository,
        ruleRepository,
        ingestionService,
        fingerprinter,
        classifier,
        llmPort,
        marketDataPort);
    transactionService = new ExpenseTransactionService(transactionRepository, ruleRepository);
    analyticsService = new ExpenseAnalyticsService(
        userRepository, statementRepository, transactionRepository, analyticsEngine);
    reclassificationService = new ExpenseReclassificationService(
        userRepository, statementRepository, transactionRepository, ruleRepository, classifier);
  }

  // The rows still exist unchanged when they are re-read before saving
  void stubLatestRows() {
    // doAnswer, because when() would run an earlier answer and stub the wrong method
    org.mockito.Mockito.lenient().doAnswer(inv -> {
      java.util.Collection<UUID> ids = inv.getArgument(0);
      return transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId).stream()
          .filter(tx -> ids.contains(tx.getId()))
          .toList();
    }).when(transactionRepository).findAllById(anyCollection());
  }

  void stubUserPln() {
    User user = new User("user@test.pl", "hash", "Jan", "Kowalski", Role.USER, Currency.PLN);
    user.setId(userId);
    when(userRepository.findById(userId)).thenReturn(Optional.of(user));
  }

  static CommitTransactionItem commitItem(
      String fp,
      String merchantKey,
      String display,
      String phraseKey,
      String amount,
      ExpenseCategory cat,
      boolean rememberRule) {
    BigDecimal amt = new BigDecimal(amount);
    return new CommitTransactionItem(
        LocalDate.of(2026, 10, 8),
        LocalDate.of(2026, 10, 8),
        display,
        merchantKey,
        display,
        phraseKey,
        amt,
        "PLN",
        amt,
        "PLN",
        BigDecimal.ONE,
        false,
        cat.defaultFlowKind(),
        cat,
        ClassificationSource.USER_OVERRIDE,
        BigDecimal.ONE,
        fp,
        false,
        rememberRule,
        null);
  }

  static ExpenseTransaction entityTx(
      UUID id,
      UUID userId,
      LocalDate date,
      String merchantKey,
      String display,
      String phraseKey,
      String amount,
      FlowKind flowKind,
      ExpenseCategory category) {
    ExpenseTransaction tx = new ExpenseTransaction();
    tx.setId(id);
    tx.setUserId(userId);
    tx.setStatementId(UUID.randomUUID());
    tx.setTxDate(date);
    tx.setBookingDate(date);
    tx.setRawDescription(display);
    tx.setMerchantKey(merchantKey);
    tx.setMerchantDisplay(display);
    tx.setPhraseKey(phraseKey);
    BigDecimal amt = new BigDecimal(amount);
    tx.setAmount(amt);
    tx.setCurrency("PLN");
    tx.setBaseAmount(amt);
    tx.setBaseCurrency("PLN");
    tx.setFxRate(BigDecimal.ONE);
    tx.setFxDegraded(false);
    tx.setFlowKind(flowKind);
    tx.setCategory(category);
    tx.setClassificationSource(ClassificationSource.RULE_ENGINE);
    tx.setConfidence(new BigDecimal("0.94"));
    tx.setFingerprint("fp-" + id);
    return tx;
  }

  static byte[] buildMinimalPdf14(List<String> textLines) {
    StringBuilder stream = new StringBuilder();
    stream.append("BT\n/F1 10 Tf\n50 750 Td\n14 TL\n");
    for (int i = 0; i < textLines.size(); i++) {
      String escaped = textLines.get(i)
          .replace("\\", "\\\\")
          .replace("(", "\\(")
          .replace(")", "\\)");
      stream.append("(").append(escaped).append(") Tj");
      if (i < textLines.size() - 1) {
        stream.append(" T*");
      }
      stream.append("\n");
    }
    stream.append("ET\n");
    byte[] streamBytes = stream.toString().getBytes(StandardCharsets.US_ASCII);

    List<String> objects = List.of(
        "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n",
        "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n",
        "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] "
            + "/Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>\nendobj\n",
        "4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n"
    );

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.writeBytes("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII));
    List<Integer> offsets = new ArrayList<>();
    for (String obj : objects) {
      offsets.add(out.size());
      out.writeBytes(obj.getBytes(StandardCharsets.US_ASCII));
    }
    offsets.add(out.size());
    out.writeBytes(String.format(
        Locale.ROOT, "5 0 obj\n<< /Length %d >>\nstream\n", streamBytes.length)
        .getBytes(StandardCharsets.US_ASCII));
    out.writeBytes(streamBytes);
    out.writeBytes("endstream\nendobj\n".getBytes(StandardCharsets.US_ASCII));

    int xrefOffset = out.size();
    StringBuilder xref = new StringBuilder();
    xref.append("xref\n0 ").append(offsets.size() + 1).append("\n");
    xref.append("0000000000 65535 f \n");
    for (int offset : offsets) {
      xref.append(String.format(Locale.ROOT, "%010d 00000 n \n", offset));
    }
    xref.append("trailer\n<< /Size ").append(offsets.size() + 1).append(" /Root 1 0 R >>\n");
    xref.append("startxref\n").append(xrefOffset).append("\n%%EOF\n");
    out.writeBytes(xref.toString().getBytes(StandardCharsets.US_ASCII));
    return out.toByteArray();
  }

  static final class StubMarketDataPort implements MarketDataPort {
    final Map<String, FxSeries> fxSeries = new LinkedHashMap<>();
    boolean throwOnFx;

    void withFx(String from, String to, String spotRate) {
      fxSeries.put(from + ":" + to, new FxSeries(from, to, new BigDecimal(spotRate), new TreeMap<>()));
    }

    @Override
    public BigDecimal getExchangeRate(Currency from, Currency to, LocalDate date) {
      return BigDecimal.ONE;
    }

    @Override
    public BigDecimal getNbpTaxRate(Currency from, Currency to, LocalDate eventDate) {
      return getExchangeRate(from, to, eventDate);
    }

    @Override
    public List<ExternalInstrument> searchInstruments(String query) {
      return List.of();
    }

    @Override
    public Map<String, MarketQuote> getBatchQuotes(Collection<String> symbols) {
      return Map.of();
    }

    @Override
    public Map<String, PriceHistory> getBatchHistory(Collection<String> symbols, LocalDate startDate) {
      return Map.of();
    }

    @Override
    public Map<String, FxSeries> getBatchFxHistory(
        Collection<CurrencyPair> pairs, LocalDate startDate, LocalDate endDate) {
      if (throwOnFx) {
        throw new IllegalStateException("FX service unavailable");
      }
      Map<String, FxSeries> out = new LinkedHashMap<>();
      for (CurrencyPair pair : pairs) {
        if (fxSeries.containsKey(pair.key())) {
          out.put(pair.key(), fxSeries.get(pair.key()));
        }
      }
      return out;
    }

    @Override
    public BigDecimal getCurrentCpi() {
      return BigDecimal.ZERO;
    }

    @Override
    public InflationSnapshot getInflation() {
      return new InflationSnapshot(BigDecimal.ZERO, Map.of());
    }
  }

  static final class StubLlmPort implements ExpenseLlmPort {
    boolean enabled;
    LlmClassificationContext capturedContext;
    Map<String, LlmCategorySuggestion> suggestions = Map.of();
    boolean throwOnClassify;

    @Override
    public boolean isEnabled() {
      return enabled;
    }

    @Override
    public String providerName() {
      return enabled ? "ollama" : "none";
    }

    @Override
    public String modelName() {
      return enabled ? "tev1:4b" : "";
    }

    @Override
    public Map<String, LlmCategorySuggestion> classifyUnknowns(List<LlmClassifyInput> items) {
      if (throwOnClassify) {
        throw new IllegalStateException("LLM unavailable");
      }
      return suggestions;
    }

    @Override
    public Map<String, LlmCategorySuggestion> classifyUnknowns(
        List<LlmClassifyInput> items, LlmClassificationContext context) {
      capturedContext = context;
      return classifyUnknowns(items);
    }
  }
}
