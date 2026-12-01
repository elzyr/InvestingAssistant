package pl.investassist.expense.service;

import static pl.investassist.expense.service.ExpenseRuleSupport.persistLearnedRule;
import static pl.investassist.expense.service.ExpenseRuleSupport.resolveRuleTarget;
import static pl.investassist.expense.service.ExpenseRuleSupport.toTransactionResponse;
import static pl.investassist.expense.service.ExpenseRuleSupport.truncate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.expense.ExpenseSupport;
import pl.investassist.expense.dto.request.UpdateExpenseTransactionRequest;
import pl.investassist.expense.dto.response.ExpenseTransactionResponse;
import pl.investassist.expense.dto.response.MerchantRuleResponse;
import pl.investassist.expense.entity.ExpenseMerchantRule;
import pl.investassist.expense.entity.ExpenseTransaction;
import pl.investassist.expense.enums.ClassificationSource;
import pl.investassist.expense.enums.FlowKind;
import pl.investassist.expense.enums.RuleMatchType;
import pl.investassist.expense.repository.ExpenseMerchantRuleRepository;
import pl.investassist.expense.repository.ExpenseTransactionRepository;
import pl.investassist.expense.service.ExpenseRuleSupport.RuleTarget;

@Service
public class ExpenseTransactionService {

  private final ExpenseTransactionRepository transactionRepository;
  private final ExpenseMerchantRuleRepository ruleRepository;

  public ExpenseTransactionService(
      ExpenseTransactionRepository transactionRepository,
      ExpenseMerchantRuleRepository ruleRepository) {
    this.transactionRepository = transactionRepository;
    this.ruleRepository = ruleRepository;
  }

  @Transactional
  public ExpenseTransactionResponse updateTransaction(
      UUID userId, UUID transactionId, UpdateExpenseTransactionRequest request) {
    ExpenseTransaction tx = transactionRepository.findByIdAndUserId(transactionId, userId)
        .orElseThrow(() -> new ResourceNotFoundException("error.resource_not_found"));

    FlowKind newFlowKind = ExpenseSupport.resolveFlowKind(
        request.category(), request.flowKind(), tx.getAmount());
    tx.setCategory(request.category());
    tx.setFlowKind(newFlowKind);
    tx.setClassificationSource(ClassificationSource.USER_OVERRIDE);
    tx.setConfidence(BigDecimal.ONE);
    if (request.excluded() != null) {
      tx.setExcluded(request.excluded());
    }
    if (request.userNote() != null) {
      String trimmedNote = request.userNote().trim();
      tx.setUserNote(trimmedNote.isEmpty() ? null : truncate(trimmedNote, 255));
    }

    ExpenseTransaction saved = transactionRepository.save(tx);

    RuleTarget ruleTarget = resolveRuleTarget(
        saved.getMerchantKey(), saved.getPhraseKey(), saved.getMerchantDisplay());

    if (Boolean.TRUE.equals(request.rememberRule()) && ruleTarget != null) {
      persistLearnedRule(ruleRepository, userId, ruleTarget, saved.getCategory(), saved.getFlowKind());
    }

    if (Boolean.TRUE.equals(request.applyToMatching()) && ruleTarget != null) {
      List<ExpenseTransaction> matching = ruleTarget.matchType() == RuleMatchType.PHRASE
          ? transactionRepository.findAllByUserIdAndPhraseKey(userId, ruleTarget.matchKey())
          : transactionRepository.findAllByUserIdAndMerchantKey(userId, ruleTarget.matchKey());
      List<ExpenseTransaction> updatedBatch = new ArrayList<>();
      int savedSign = saved.getAmount() != null ? saved.getAmount().signum() : 0;
      for (ExpenseTransaction other : matching) {
        // Individually chosen categories survive "apply to matching"
        if (other.getId().equals(saved.getId())
            || other.getClassificationSource() == ClassificationSource.USER_OVERRIDE) {
          continue;
        }
        int otherSign = other.getAmount() != null ? other.getAmount().signum() : 0;
        if ((savedSign != 0 && otherSign != savedSign)
            || !ExpenseSupport.isFlowCompatibleWithAmount(saved.getFlowKind(), other.getAmount())) {
          continue;
        }
        other.setCategory(saved.getCategory());
        other.setFlowKind(saved.getFlowKind());
        other.setClassificationSource(ClassificationSource.USER_RULE);
        other.setConfidence(BigDecimal.ONE);
        updatedBatch.add(other);
      }
      if (!updatedBatch.isEmpty()) {
        transactionRepository.saveAll(updatedBatch);
      }
    }

    return toTransactionResponse(saved, saved.isRecurring());
  }

  @Transactional(readOnly = true)
  public List<MerchantRuleResponse> listRules(UUID userId) {
    return ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId).stream()
        .map(ExpenseRuleSupport::toRuleResponse)
        .toList();
  }

  @Transactional
  public void deleteRule(UUID userId, UUID ruleId) {
    ExpenseMerchantRule rule = ruleRepository.findByIdAndUserId(ruleId, userId)
        .orElseThrow(() -> new ResourceNotFoundException("error.resource_not_found"));
    ruleRepository.delete(rule);
  }
}
