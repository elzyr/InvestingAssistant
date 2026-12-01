package pl.investassist.expense.service;

import static pl.investassist.expense.service.ExpenseRuleSupport.truncate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.expense.ExpenseSupport;
import pl.investassist.expense.classifier.ClassifiableRow;
import pl.investassist.expense.classifier.ClassifiedTransaction;
import pl.investassist.expense.classifier.ExpenseClassifier;
import pl.investassist.expense.classifier.MerchantRuleSnapshot;
import pl.investassist.expense.dto.request.ReclassifyExpensesRequest;
import pl.investassist.expense.dto.response.ReclassifyExpensesResponse;
import pl.investassist.expense.entity.ExpenseTransaction;
import pl.investassist.expense.enums.ClassificationSource;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;
import pl.investassist.expense.repository.ExpenseMerchantRuleRepository;
import pl.investassist.expense.repository.ExpenseStatementRepository;
import pl.investassist.expense.repository.ExpenseTransactionRepository;

@Service
public class ExpenseReclassificationService {

  private static final Logger log = LoggerFactory.getLogger(ExpenseReclassificationService.class);
  private static final int ID_CHUNK_SIZE = 1000;

  private final TransactionTemplate transactionTemplate;
  private final UserRepository userRepository;
  private final ExpenseStatementRepository statementRepository;
  private final ExpenseTransactionRepository transactionRepository;
  private final ExpenseMerchantRuleRepository ruleRepository;
  private final ExpenseClassifier classifier;

  public ExpenseReclassificationService(
      UserRepository userRepository,
      ExpenseStatementRepository statementRepository,
      ExpenseTransactionRepository transactionRepository,
      ExpenseMerchantRuleRepository ruleRepository,
      ExpenseClassifier classifier) {
    this(userRepository, statementRepository, transactionRepository, ruleRepository, classifier, null);
  }

  @Autowired
  public ExpenseReclassificationService(
      UserRepository userRepository,
      ExpenseStatementRepository statementRepository,
      ExpenseTransactionRepository transactionRepository,
      ExpenseMerchantRuleRepository ruleRepository,
      ExpenseClassifier classifier,
      PlatformTransactionManager transactionManager) {
    this.transactionTemplate =
        transactionManager != null ? new TransactionTemplate(transactionManager) : null;
    this.userRepository = userRepository;
    this.statementRepository = statementRepository;
    this.transactionRepository = transactionRepository;
    this.ruleRepository = ruleRepository;
    this.classifier = classifier;
  }

  public ReclassifyExpensesResponse reclassifyTransactions(
      UUID userId, ReclassifyExpensesRequest request) {
    LocalDate from = request != null ? request.from() : null;
    LocalDate to = request != null ? request.to() : null;
    UUID statementId = request != null ? request.statementId() : null;
    boolean includeManualOverrides =
        request != null && Boolean.TRUE.equals(request.includeManualOverrides());

    if (statementId != null) {
      statementRepository.findByIdAndUserId(statementId, userId)
          .orElseThrow(() -> new ResourceNotFoundException("error.resource_not_found"));
    }

    List<ExpenseTransaction> allUserTxs =
        transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId);
    List<ExpenseTransaction> eligible = new ArrayList<>();
    for (ExpenseTransaction tx : allUserTxs) {
      if (statementId != null && !statementId.equals(tx.getStatementId())) {
        continue;
      }
      if (from != null && (tx.getTxDate() == null || tx.getTxDate().isBefore(from))) {
        continue;
      }
      if (to != null && (tx.getTxDate() == null || tx.getTxDate().isAfter(to))) {
        continue;
      }
      if (tx.isExcluded()) {
        continue;
      }
      if (!includeManualOverrides && tx.getClassificationSource() == ClassificationSource.USER_OVERRIDE) {
        continue;
      }
      eligible.add(tx);
    }

    if (eligible.isEmpty()) {
      return new ReclassifyExpensesResponse(0, 0, false, null);
    }

    String accountOwnerName =
        userRepository.findById(userId).map(ExpenseRuleSupport::resolveOwnerName).orElse(null);
    List<MerchantRuleSnapshot> userRules = ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)
        .stream()
        .map(r -> new MerchantRuleSnapshot(
            r.getMatchType(), r.getMatchKey(), r.getCategory(), r.getFlowKind()))
        .toList();

    List<ClassifiableRow> classifiable = new ArrayList<>(eligible.size());
    for (int i = 0; i < eligible.size(); i++) {
      ExpenseTransaction tx = eligible.get(i);
      String rowId = tx.getId() != null ? tx.getId().toString() : String.valueOf(i);
      classifiable.add(new ClassifiableRow(
          rowId, tx.getTxDate(), tx.getRawDescription(), tx.getAmount(), tx.getCurrency()));
    }

    ExpenseClassifier.ClassificationBatchResult batch =
        classifier.classifyBatchWithMeta(classifiable, userRules, true, accountOwnerName);

    List<ExpenseTransaction> candidates = new ArrayList<>();
    for (int i = 0; i < eligible.size(); i++) {
      ExpenseTransaction tx = eligible.get(i);
      ClassifiedTransaction cls = batch.transactions().get(i);
      if (!ExpenseSupport.isFlowCompatibleWithAmount(cls.flowKind(), tx.getAmount())) {
        continue;
      }
      // A choice the user applied is only replaced by another user rule
      if (!includeManualOverrides
          && tx.getClassificationSource() == ClassificationSource.USER_RULE
          && cls.source() != ClassificationSource.USER_RULE) {
        continue;
      }
      if (cls.source() == ClassificationSource.FALLBACK
          && (batch.aiWarning() != null
              || !batch.aiUsed()
              || tx.getClassificationSource() == ClassificationSource.LLM
              || tx.getClassificationSource() == ClassificationSource.USER_OVERRIDE
              || tx.getClassificationSource() == ClassificationSource.USER_RULE
              || (tx.getClassificationSource() == ClassificationSource.FALLBACK
                  && tx.getCategory() == cls.category()
                  && tx.getFlowKind() == cls.flowKind()))) {
        continue;
      }

      String candidateMerchantKey = truncate(cls.merchantKey(), 160);
      String effectiveMerchantKey =
          candidateMerchantKey != null && !candidateMerchantKey.isBlank()
              ? candidateMerchantKey
              : tx.getMerchantKey();
      String candidateMerchantDisplay = truncate(cls.merchantDisplay(), 160);
      String effectiveMerchantDisplay =
          candidateMerchantDisplay != null && !candidateMerchantDisplay.isBlank()
              ? candidateMerchantDisplay
              : tx.getMerchantDisplay();
      String nextPhraseKey = truncate(cls.phraseKey(), 160);
      ExpenseCategory nextCategory = cls.category();
      FlowKind nextFlowKind = cls.flowKind();
      ClassificationSource nextSource = cls.source();
      BigDecimal nextConfidence = ExpenseSupport.scale2(cls.confidence());

      boolean changed = !Objects.equals(tx.getMerchantKey(), effectiveMerchantKey)
          || !Objects.equals(tx.getMerchantDisplay(), effectiveMerchantDisplay)
          || !Objects.equals(tx.getPhraseKey(), nextPhraseKey)
          || tx.getCategory() != nextCategory
          || tx.getFlowKind() != nextFlowKind
          || tx.getClassificationSource() != nextSource
          || tx.getConfidence() == null
          || tx.getConfidence().compareTo(nextConfidence) != 0;

      if (changed) {
        tx.setMerchantKey(effectiveMerchantKey);
        tx.setMerchantDisplay(effectiveMerchantDisplay);
        tx.setPhraseKey(nextPhraseKey);
        tx.setCategory(nextCategory);
        tx.setFlowKind(nextFlowKind);
        tx.setClassificationSource(nextSource);
        tx.setConfidence(nextConfidence);
        candidates.add(tx);
      }
    }

    int updated = saveReclassified(candidates, includeManualOverrides);

    return new ReclassifyExpensesResponse(
        eligible.size(), updated, batch.aiUsed(), batch.aiWarning());
  }

  private int saveReclassified(List<ExpenseTransaction> candidates, boolean includeManualOverrides) {
    if (transactionTemplate == null) {
      List<ExpenseTransaction> toSave = filterConcurrentlyOverridden(candidates, includeManualOverrides);
      if (!toSave.isEmpty()) {
        transactionRepository.saveAll(toSave);
      }
      return toSave.size();
    }
    int saved = 0;
    // One transaction per row, so a parallel user edit cannot roll back the others
    for (ExpenseTransaction candidate : candidates) {
      try {
        Boolean written = transactionTemplate.execute(status -> {
          if (filterConcurrentlyOverridden(List.of(candidate), includeManualOverrides).isEmpty()) {
            return false;
          }
          transactionRepository.save(candidate);
          return true;
        });
        if (Boolean.TRUE.equals(written)) {
          saved++;
        }
      } catch (OptimisticLockingFailureException e) {
        log.warn("Skipping reclassification of concurrently edited transaction {}", candidate.getId());
      }
    }
    return saved;
  }

  private List<ExpenseTransaction> filterConcurrentlyOverridden(
      List<ExpenseTransaction> candidates, boolean includeManualOverrides) {
    if (candidates.isEmpty()) {
      return candidates;
    }
    List<UUID> ids = candidates.stream()
        .map(ExpenseTransaction::getId)
        .filter(Objects::nonNull)
        .toList();
    if (ids.isEmpty()) {
      return candidates;
    }
    Map<UUID, ExpenseTransaction> latestById = new HashMap<>();
    for (int i = 0; i < ids.size(); i += ID_CHUNK_SIZE) {
      List<UUID> chunk = ids.subList(i, Math.min(i + ID_CHUNK_SIZE, ids.size()));
      Iterable<ExpenseTransaction> found = transactionRepository.findAllById(chunk);
      if (found != null) {
        for (ExpenseTransaction latest : found) {
          latestById.put(latest.getId(), latest);
        }
      }
    }
    List<ExpenseTransaction> filtered = new ArrayList<>(candidates.size());
    for (ExpenseTransaction candidate : candidates) {
      ExpenseTransaction latest = candidate.getId() != null ? latestById.get(candidate.getId()) : null;
      // A row deleted or edited meanwhile would fail the write on its version check
      if (candidate.getId() != null
          && (latest == null
              || (!includeManualOverrides
                  && latest.getClassificationSource() == ClassificationSource.USER_OVERRIDE)
              || !Objects.equals(latest.getVersion(), candidate.getVersion()))) {
        continue;
      }
      filtered.add(candidate);
    }
    return filtered;
  }
}
