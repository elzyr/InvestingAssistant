package pl.investassist.expense.service;

import static pl.investassist.expense.service.ExpenseRuleSupport.isLearnable;
import static pl.investassist.expense.service.ExpenseRuleSupport.persistLearnedRule;
import static pl.investassist.expense.service.ExpenseRuleSupport.resolveBaseCurrency;
import static pl.investassist.expense.service.ExpenseRuleSupport.resolveRuleTarget;
import static pl.investassist.expense.service.ExpenseRuleSupport.toStatementSummary;
import static pl.investassist.expense.service.ExpenseRuleSupport.truncate;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.enums.Currency;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.expense.ExpenseSupport;
import pl.investassist.expense.classifier.ClassifiableRow;
import pl.investassist.expense.classifier.ClassifiedTransaction;
import pl.investassist.expense.classifier.ExpenseClassifier;
import pl.investassist.expense.classifier.MerchantRuleSnapshot;
import pl.investassist.expense.dto.request.CommitStatementRequest;
import pl.investassist.expense.dto.request.CommitTransactionItem;
import pl.investassist.expense.dto.response.ExpenseStatusResponse;
import pl.investassist.expense.dto.response.PreviewTransactionItem;
import pl.investassist.expense.dto.response.StatementPreviewResponse;
import pl.investassist.expense.dto.response.StatementSummaryResponse;
import pl.investassist.expense.entity.ExpenseStatement;
import pl.investassist.expense.entity.ExpenseTransaction;
import pl.investassist.expense.enums.BankProfile;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;
import pl.investassist.expense.enums.RuleMatchType;
import pl.investassist.expense.enums.StatementFormat;
import pl.investassist.expense.llm.ExpenseLlmPort;
import pl.investassist.expense.parser.IngestedStatement;
import pl.investassist.expense.parser.ParsedTransactionRow;
import pl.investassist.expense.parser.ReconciliationResult;
import pl.investassist.expense.parser.StatementIngestionService;
import pl.investassist.expense.parser.TransactionFingerprinter;
import pl.investassist.expense.repository.ExpenseMerchantRuleRepository;
import pl.investassist.expense.repository.ExpenseStatementRepository;
import pl.investassist.expense.repository.ExpenseTransactionRepository;
import pl.investassist.expense.service.ExpenseRuleSupport.RuleTarget;
import pl.investassist.marketdata.model.CurrencyPair;
import pl.investassist.marketdata.model.FxSeries;
import pl.investassist.marketdata.port.CurrencyDataPort;

@Service
public class ExpenseStatementImportService {

  private static final Logger log = LoggerFactory.getLogger(ExpenseStatementImportService.class);
  private static final int FINGERPRINT_CHUNK_SIZE = 1000;

  private final UserRepository userRepository;
  private final ExpenseStatementRepository statementRepository;
  private final ExpenseTransactionRepository transactionRepository;
  private final ExpenseMerchantRuleRepository ruleRepository;
  private final StatementIngestionService ingestionService;
  private final TransactionFingerprinter fingerprinter;
  private final ExpenseClassifier classifier;
  private final ExpenseLlmPort llmPort;
  private final CurrencyDataPort currencyDataPort;

  public ExpenseStatementImportService(
      UserRepository userRepository,
      ExpenseStatementRepository statementRepository,
      ExpenseTransactionRepository transactionRepository,
      ExpenseMerchantRuleRepository ruleRepository,
      StatementIngestionService ingestionService,
      TransactionFingerprinter fingerprinter,
      ExpenseClassifier classifier,
      ExpenseLlmPort llmPort,
      CurrencyDataPort currencyDataPort) {
    this.userRepository = userRepository;
    this.statementRepository = statementRepository;
    this.transactionRepository = transactionRepository;
    this.ruleRepository = ruleRepository;
    this.ingestionService = ingestionService;
    this.fingerprinter = fingerprinter;
    this.classifier = classifier;
    this.llmPort = llmPort;
    this.currencyDataPort = currencyDataPort;
  }

  @Transactional(readOnly = true)
  public ExpenseStatusResponse getStatus(UUID userId) {
    String baseCurrency = resolveBaseCurrency(userRepository, userId);
    List<String> profiles = Arrays.stream(BankProfile.values()).map(Enum::name).toList();
    return new ExpenseStatusResponse(
        llmPort.isEnabled(),
        llmPort.providerName(),
        llmPort.modelName(),
        baseCurrency,
        StatementIngestionService.MAX_FILE_SIZE_BYTES,
        List.of(StatementFormat.PDF.name(), StatementFormat.CSV.name()),
        profiles);
  }

  public StatementPreviewResponse previewStatement(
      UUID userId,
      MultipartFile file,
      BankProfile bankProfile,
      boolean useAi,
      String accountLabel) {
    if (file == null || file.isEmpty()) {
      throw new IllegalArgumentException("error.expense_empty_file");
    }
    byte[] bytes;
    try {
      bytes = file.getBytes();
    } catch (IOException e) {
      throw new IllegalArgumentException("error.expense_empty_file", e);
    }

    String fileName = file.getOriginalFilename();
    IngestedStatement ingested = ingestionService.ingest(fileName, bytes, bankProfile);

    List<ParsedTransactionRow> rows = ingested.rows().stream()
        .filter(r -> ExpenseSupport.scale2(r.amount()).signum() != 0)
        .toList();
    ReconciliationResult reconciliation = ingested.reconciliation();
    List<String> warnings = new ArrayList<>(ingested.warnings());
    if (rows.size() < ingested.rows().size()) {
      warnings.add("Skipped zero-amount rows: " + (ingested.rows().size() - rows.size()));
    }

    if (rows.isEmpty()) {
      throw new IllegalArgumentException("error.expense_no_transactions");
    }

    Optional<User> user = userRepository.findById(userId);
    String baseCurrency = user
        .map(User::getBaseCurrency)
        .map(Enum::name)
        .orElse(Currency.PLN.name());
    String accountOwnerName = user.map(ExpenseRuleSupport::resolveOwnerName).orElse(null);
    List<String> legacyFingerprints = fingerprinter.computeFingerprints(rows);
    List<String> scopedFingerprints = ingested.accountNumber() != null
        ? fingerprinter.computeFingerprints(rows, ingested.accountNumber())
        : legacyFingerprints;
    Set<String> candidates = new LinkedHashSet<>(scopedFingerprints);
    candidates.addAll(legacyFingerprints);
    Set<String> existingFingerprints =
        findExistingFingerprintsChunked(userId, List.copyOf(candidates));
    // Rows stored without an account number still count as duplicates
    List<String> fingerprints = new ArrayList<>(rows.size());
    for (int i = 0; i < rows.size(); i++) {
      boolean storedWithoutAccount = existingFingerprints.contains(legacyFingerprints.get(i))
          && !existingFingerprints.contains(scopedFingerprints.get(i));
      fingerprints.add(storedWithoutAccount ? legacyFingerprints.get(i) : scopedFingerprints.get(i));
    }
    boolean alreadyUploaded =
        statementRepository.existsByUserIdAndFileHashSha256(userId, ingested.fileHashSha256());

    List<MerchantRuleSnapshot> userRules = ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)
        .stream()
        .map(r -> new MerchantRuleSnapshot(r.getMatchType(), r.getMatchKey(), r.getCategory(), r.getFlowKind()))
        .toList();

    List<ClassifiableRow> classifiable = new ArrayList<>(rows.size());
    for (int i = 0; i < rows.size(); i++) {
      ParsedTransactionRow r = rows.get(i);
      classifiable.add(new ClassifiableRow(
          String.valueOf(i), r.txDate(), r.rawDescription(), r.amount(), r.currency()));
    }
    ExpenseClassifier.ClassificationBatchResult classification =
        classifier.classifyBatchWithMeta(classifiable, userRules, useAi, accountOwnerName);
    boolean aiUsed = classification.aiUsed();

    Map<String, FxSeries> fxMap = loadFxHistorySafe(rows, baseCurrency);

    List<PreviewTransactionItem> previewItems = new ArrayList<>(rows.size());
    int duplicateCount = 0;
    int needsReviewCount = 0;
    int fxDegradedCount = 0;

    for (int i = 0; i < rows.size(); i++) {
      ParsedTransactionRow row = rows.get(i);
      ClassifiedTransaction cls = classification.transactions().get(i);
      String fp = fingerprints.get(i);
      boolean duplicate = existingFingerprints.contains(fp);
      if (duplicate) {
        duplicateCount++;
      } else if (cls.needsReview()) {
        needsReviewCount++;
      }

      FxConversion fx = convertToBase(row.amount(), row.currency(), baseCurrency, row.txDate(), fxMap);
      if (fx.degraded) {
        fxDegradedCount++;
      }

      previewItems.add(new PreviewTransactionItem(
          String.valueOf(i),
          row.txDate(),
          row.bookingDate(),
          row.rawDescription(),
          cls.merchantKey(),
          cls.merchantDisplay(),
          cls.phraseKey(),
          cls.intermediary(),
          row.amount(),
          row.currency(),
          fx.baseAmount,
          baseCurrency,
          fx.rate,
          fx.degraded,
          cls.flowKind(),
          cls.category(),
          cls.source(),
          cls.confidence(),
          cls.needsReview(),
          duplicate,
          fp));
    }

    LocalDate periodStart = ingested.periodStart();
    LocalDate periodEnd = ingested.periodEnd();
    if (periodStart == null || periodEnd == null) {
      for (ParsedTransactionRow row : rows) {
        if (row.txDate() != null) {
          if (periodStart == null || row.txDate().isBefore(periodStart)) {
            periodStart = row.txDate();
          }
          if (periodEnd == null || row.txDate().isAfter(periodEnd)) {
            periodEnd = row.txDate();
          }
        }
      }
    }

    return new StatementPreviewResponse(
        ingested.fileName(),
        ingested.fileHashSha256(),
        alreadyUploaded,
        ingested.format(),
        ingested.detectedBankProfile(),
        ingested.currency(),
        baseCurrency,
        periodStart,
        periodEnd,
        reconciliation,
        aiUsed,
        classification.aiWarning(),
        fxDegradedCount,
        List.copyOf(warnings),
        duplicateCount,
        needsReviewCount,
        List.copyOf(previewItems));
  }

  @Transactional
  public StatementSummaryResponse commitStatement(UUID userId, CommitStatementRequest request) {
    List<CommitTransactionItem> items = request.transactions() != null ? request.transactions() : List.of();
    for (CommitTransactionItem item : items) {
      validateCommitItem(item);
    }
    List<String> candidateFingerprints = items.stream()
        .map(CommitTransactionItem::fingerprint)
        .filter(fp -> fp != null && !fp.isBlank())
        .toList();

    Set<String> existingFingerprints = findExistingFingerprintsChunked(userId, candidateFingerprints);
    Set<String> seenInBatch = new HashSet<>();

    List<CommitTransactionItem> toSave = new ArrayList<>();
    List<FlowKind> resolvedFlows = new ArrayList<>();
    int skippedDuplicates = 0;
    for (CommitTransactionItem item : items) {
      FlowKind resolvedFlow =
          ExpenseSupport.resolveFlowKind(item.category(), item.flowKind(), item.amount());
      String fp = item.fingerprint();
      if (existingFingerprints.contains(fp) || !seenInBatch.add(fp)) {
        skippedDuplicates++;
        continue;
      }
      toSave.add(item);
      resolvedFlows.add(resolvedFlow);
    }

    String fileHash = truncate(request.fileHashSha256(), 64);
    if (toSave.isEmpty() && !items.isEmpty() && fileHash != null && !fileHash.isBlank()) {
      Optional<ExpenseStatement> existingStmt =
          statementRepository.findFirstByUserIdAndFileHashSha256OrderByCreatedAtDesc(userId, fileHash);
      if (existingStmt.isPresent()) {
        ExpenseStatement st = existingStmt.get();
        return new StatementSummaryResponse(
            st.getId(),
            st.getFileName(),
            st.getFormat(),
            st.getBankProfile(),
            st.getAccountLabel(),
            st.getCurrency(),
            st.getPeriodStart(),
            st.getPeriodEnd(),
            st.getReconciliationStatus(),
            st.getReconciliationDelta(),
            0,
            skippedDuplicates,
            st.getCreatedAt() != null ? st.getCreatedAt().toInstant(ZoneOffset.UTC) : Instant.now());
      }
    }
    if (toSave.isEmpty() && !items.isEmpty()) {
      return new StatementSummaryResponse(
          null,
          truncate(request.fileName(), 255),
          request.format(),
          request.bankProfile(),
          truncate(request.accountLabel(), 120),
          truncate(Currency.normalizeCode(request.currency(), "PLN"), 8),
          request.periodStart(),
          request.periodEnd(),
          request.reconciliationStatus(),
          request.reconciliationDelta(),
          0,
          skippedDuplicates,
          Instant.now());
    }

    ExpenseStatement statement = new ExpenseStatement();
    statement.setUserId(userId);
    statement.setFileName(truncate(request.fileName(), 255));
    statement.setFileHashSha256(fileHash);
    statement.setFormat(request.format());
    statement.setBankProfile(request.bankProfile());
    statement.setAccountLabel(truncate(request.accountLabel(), 120));
    statement.setCurrency(truncate(Currency.normalizeCode(request.currency(), "PLN"), 8));
    statement.setPeriodStart(request.periodStart());
    statement.setPeriodEnd(request.periodEnd());
    statement.setOpeningBalance(request.openingBalance());
    statement.setClosingBalance(request.closingBalance());
    statement.setCalculatedInflows(
        request.calculatedInflows() != null ? request.calculatedInflows() : BigDecimal.ZERO);
    statement.setCalculatedOutflows(
        request.calculatedOutflows() != null ? request.calculatedOutflows() : BigDecimal.ZERO);
    statement.setReconciliationStatus(request.reconciliationStatus());
    statement.setReconciliationDelta(request.reconciliationDelta());
    statement.setParsedCount(toSave.size());
    statement.setSkippedDuplicates(skippedDuplicates);

    ExpenseStatement savedStatement = statementRepository.save(statement);

    List<ExpenseTransaction> txEntities = new ArrayList<>(toSave.size());
    Map<RuleKey, LearnedRule> learnedRules = new LinkedHashMap<>();
    for (int i = 0; i < toSave.size(); i++) {
      CommitTransactionItem item = toSave.get(i);
      FlowKind flowKind = resolvedFlows.get(i);
      ExpenseTransaction tx = new ExpenseTransaction();
      tx.setUserId(userId);
      tx.setStatementId(savedStatement.getId());
      tx.setTxDate(item.txDate());
      tx.setBookingDate(item.bookingDate() != null ? item.bookingDate() : item.txDate());
      tx.setRawDescription(item.rawDescription());
      tx.setMerchantKey(truncate(item.merchantKey(), 160));
      tx.setMerchantDisplay(truncate(item.merchantDisplay(), 160));
      tx.setPhraseKey(truncate(item.phraseKey(), 160));
      tx.setAmount(ExpenseSupport.scale2(item.amount()));
      tx.setCurrency(truncate(Currency.normalizeCode(item.currency(), "PLN"), 8));
      tx.setBaseAmount(ExpenseSupport.scale2(item.baseAmount()));
      tx.setBaseCurrency(truncate(Currency.normalizeCode(item.baseCurrency(), "PLN"), 8));
      tx.setFxRate(item.fxRate() != null ? item.fxRate() : BigDecimal.ONE);
      tx.setFxDegraded(Boolean.TRUE.equals(item.fxDegraded()));
      tx.setFlowKind(flowKind);
      tx.setCategory(item.category());
      tx.setClassificationSource(item.classificationSource());
      tx.setConfidence(ExpenseSupport.scale2(item.confidence() != null ? item.confidence() : BigDecimal.ONE));
      tx.setRecurring(false);
      tx.setExcluded(Boolean.TRUE.equals(item.excluded()));
      tx.setFingerprint(truncate(item.fingerprint(), 64));
      tx.setUserNote(truncate(item.userNote(), 255));
      txEntities.add(tx);

      if (Boolean.TRUE.equals(item.rememberRule())) {
        RuleTarget target = resolveRuleTarget(
            item.merchantKey(), item.phraseKey(), item.merchantDisplay());
        if (target != null && isLearnable(item.category(), flowKind)) {
          learnedRules.put(
              new RuleKey(target.matchType(), target.matchKey()),
              new LearnedRule(target, item.category(), flowKind));
        }
      }
    }
    learnedRules.values().forEach(
        rule -> persistLearnedRule(ruleRepository, userId, rule.target(), rule.category(), rule.flowKind()));

    if (!txEntities.isEmpty()) {
      transactionRepository.saveAll(txEntities);
    }

    return toStatementSummary(savedStatement);
  }

  @Transactional(readOnly = true)
  public List<StatementSummaryResponse> listStatements(UUID userId) {
    return statementRepository.findAllByUserIdOrderByCreatedAtDesc(userId).stream()
        .map(ExpenseRuleSupport::toStatementSummary)
        .toList();
  }

  @Transactional
  public void deleteStatement(UUID userId, UUID statementId) {
    ExpenseStatement statement = statementRepository.findByIdAndUserId(statementId, userId)
        .orElseThrow(() -> new ResourceNotFoundException("error.resource_not_found"));
    statementRepository.delete(statement);
  }

  private Set<String> findExistingFingerprintsChunked(UUID userId, List<String> fingerprints) {
    if (fingerprints == null || fingerprints.isEmpty()) {
      return Set.of();
    }
    Set<String> existing = new HashSet<>();
    for (int i = 0; i < fingerprints.size(); i += FINGERPRINT_CHUNK_SIZE) {
      List<String> chunk = fingerprints.subList(i, Math.min(i + FINGERPRINT_CHUNK_SIZE, fingerprints.size()));
      Set<String> chunkMatches = transactionRepository.findExistingFingerprints(userId, chunk);
      if (chunkMatches != null) {
        existing.addAll(chunkMatches);
      }
    }
    return existing;
  }

  private static void validateCommitItem(CommitTransactionItem item) {
    if (item == null || item.txDate() == null) {
      throw new IllegalArgumentException("Transaction date is required");
    }
    if (item.amount() == null || item.amount().compareTo(BigDecimal.ZERO) == 0) {
      throw new IllegalArgumentException("Transaction amount must be non-zero");
    }
    if (item.baseAmount() == null || item.baseAmount().signum() * item.amount().signum() < 0) {
      throw new IllegalArgumentException("Base amount must match transaction amount sign");
    }
    if (item.fxRate() == null || item.fxRate().compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("FX rate must be positive");
    }
    if (!isThreeLetterCurrency(item.currency()) || !isThreeLetterCurrency(item.baseCurrency())) {
      throw new IllegalArgumentException("Currency must be a 3-letter code");
    }
  }

  private static boolean isThreeLetterCurrency(String code) {
    if (code == null) {
      return false;
    }
    String trimmed = code.trim();
    return trimmed.length() == 3
        && Character.isLetter(trimmed.charAt(0))
        && Character.isLetter(trimmed.charAt(1))
        && Character.isLetter(trimmed.charAt(2));
  }

  private Map<String, FxSeries> loadFxHistorySafe(
      List<ParsedTransactionRow> rows, String baseCurrency) {
    if (currencyDataPort == null || rows.isEmpty() || !isSupportedCurrency(baseCurrency)) {
      return Map.of();
    }
    Set<CurrencyPair> pairs = new LinkedHashSet<>();
    LocalDate minDate = null;
    LocalDate maxDate = null;
    for (ParsedTransactionRow row : rows) {
      String curr = Currency.normalizeCode(row.currency(), baseCurrency);
      if (!curr.equalsIgnoreCase(baseCurrency) && isSupportedCurrency(curr)) {
        pairs.add(new CurrencyPair(curr, baseCurrency));
        if (row.txDate() != null) {
          if (minDate == null || row.txDate().isBefore(minDate)) {
            minDate = row.txDate();
          }
          if (maxDate == null || row.txDate().isAfter(maxDate)) {
            maxDate = row.txDate();
          }
        }
      }
    }
    if (pairs.isEmpty()) {
      return Map.of();
    }
    LocalDate start = minDate != null ? minDate.minusDays(7) : LocalDate.now().minusMonths(1);
    LocalDate end = maxDate != null ? maxDate : LocalDate.now();
    try {
      Map<String, FxSeries> fetched =
          currencyDataPort.getBatchFxHistory(pairs, start, end);
      return fetched != null ? fetched : Map.of();
    } catch (Exception e) {
      log.warn("FX history lookup failed, marking non-base transactions as fxDegraded: {}", e.getMessage());
      return Map.of();
    }
  }

  private static FxConversion convertToBase(
      BigDecimal amount,
      String txCurrency,
      String baseCurrency,
      LocalDate txDate,
      Map<String, FxSeries> fxMap) {
    String normCurr = Currency.normalizeCode(txCurrency, baseCurrency);
    if (normCurr.equalsIgnoreCase(baseCurrency)) {
      return new FxConversion(ExpenseSupport.scale2(amount), BigDecimal.ONE, false);
    }
    String pairKey = normCurr + ":" + baseCurrency;
    FxSeries series = fxMap.get(pairKey);
    if (series != null) {
      BigDecimal rate = series.resolveRate(txDate, true);
      if (rate != null && rate.compareTo(BigDecimal.ZERO) > 0) {
        BigDecimal converted = ExpenseSupport.scale2(amount.multiply(rate));
        return new FxConversion(converted, rate, false);
      }
    }
    return new FxConversion(ExpenseSupport.scale2(amount), BigDecimal.ONE, true);
  }

  private static boolean isSupportedCurrency(String code) {
    if (code == null || code.isBlank()) {
      return false;
    }
    try {
      Currency.valueOf(code.trim().toUpperCase(Locale.ROOT));
      return true;
    } catch (IllegalArgumentException ignored) {
      return false;
    }
  }

  private record FxConversion(BigDecimal baseAmount, BigDecimal rate, boolean degraded) {}

  private record RuleKey(RuleMatchType matchType, String matchKey) {}

  private record LearnedRule(RuleTarget target, ExpenseCategory category, FlowKind flowKind) {}
}
