package pl.investassist.expense.service;

import static pl.investassist.expense.service.ExpenseRuleSupport.analyticsMerchantKey;
import static pl.investassist.expense.service.ExpenseRuleSupport.needsReview;
import static pl.investassist.expense.service.ExpenseRuleSupport.resolveBaseCurrency;
import static pl.investassist.expense.service.ExpenseRuleSupport.toTransactionResponse;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.expense.analytics.AnalyticsTransaction;
import pl.investassist.expense.analytics.ExpenseAnalyticsEngine;
import pl.investassist.expense.analytics.ExpenseAnalyticsResult;
import pl.investassist.expense.analytics.RecurringChargeItem;
import pl.investassist.expense.dto.response.ExpenseAnalyticsResponse;
import pl.investassist.expense.dto.response.ExpenseTransactionResponse;
import pl.investassist.expense.entity.ExpenseTransaction;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;
import pl.investassist.expense.repository.ExpenseStatementRepository;
import pl.investassist.expense.repository.ExpenseTransactionRepository;

@Service
public class ExpenseAnalyticsService {

  private final UserRepository userRepository;
  private final ExpenseStatementRepository statementRepository;
  private final ExpenseTransactionRepository transactionRepository;
  private final ExpenseAnalyticsEngine analyticsEngine;

  public ExpenseAnalyticsService(
      UserRepository userRepository,
      ExpenseStatementRepository statementRepository,
      ExpenseTransactionRepository transactionRepository,
      ExpenseAnalyticsEngine analyticsEngine) {
    this.userRepository = userRepository;
    this.statementRepository = statementRepository;
    this.transactionRepository = transactionRepository;
    this.analyticsEngine = analyticsEngine;
  }

  @Transactional(readOnly = true)
  public ExpenseAnalyticsResponse getAnalytics(
      UUID userId,
      LocalDate from,
      LocalDate to,
      UUID statementId,
      ExpenseCategory category,
      boolean includeTransactions,
      String lang) {
    if (statementId != null) {
      statementRepository.findByIdAndUserId(statementId, userId)
          .orElseThrow(() -> new ResourceNotFoundException("error.resource_not_found"));
    }

    String baseCurrency = resolveBaseCurrency(userRepository, userId);
    List<ExpenseTransaction> allUserTxs =
        transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId);

    List<ExpenseTransaction> periodTxs = new ArrayList<>();
    List<ExpenseTransaction> analyticsPeriodTxs = new ArrayList<>();
    for (ExpenseTransaction tx : allUserTxs) {
      if (statementId != null && !statementId.equals(tx.getStatementId())) {
        continue;
      }
      if (from != null && tx.getTxDate().isBefore(from)) {
        continue;
      }
      if (to != null && tx.getTxDate().isAfter(to)) {
        continue;
      }
      if (category != null && tx.getCategory() != category) {
        if (category != ExpenseCategory.REFUND && tx.getFlowKind() == FlowKind.REFUND) {
          analyticsPeriodTxs.add(tx);
        }
        continue;
      }
      periodTxs.add(tx);
      analyticsPeriodTxs.add(tx);
    }

    List<AnalyticsTransaction> periodInput = analyticsPeriodTxs.stream().map(ExpenseAnalyticsService::toAnalyticsTx).toList();
    List<AnalyticsTransaction> historyInput = allUserTxs.stream().map(ExpenseAnalyticsService::toAnalyticsTx).toList();

    ExpenseAnalyticsResult result =
        analyticsEngine.analyze(periodInput, historyInput, baseCurrency, from, to);

    List<ExpenseTransactionResponse> txResponses;
    if (includeTransactions) {
      Set<String> recurringKeys = new HashSet<>();
      for (RecurringChargeItem item : result.recurringCharges()) {
        recurringKeys.add(item.merchantKey().toLowerCase(Locale.ROOT));
      }
      txResponses = periodTxs.stream()
          .map(tx -> toTransactionResponse(
              tx, tx.isRecurring() || recurringKeys.contains(analyticsMerchantKey(tx))))
          .toList();
    } else {
      txResponses = List.of();
    }

    return new ExpenseAnalyticsResponse(
        result.baseCurrency(),
        result.periodStart(),
        result.periodEnd(),
        result.kpis(),
        result.categoryBreakdown(),
        result.topMerchants(),
        result.monthlyTrend(),
        result.recurringCharges(),
        result.outliers(),
        result.insights(),
        txResponses);
  }

  private static AnalyticsTransaction toAnalyticsTx(ExpenseTransaction tx) {
    return new AnalyticsTransaction(
        tx.getId(),
        tx.getTxDate(),
        analyticsMerchantKey(tx),
        tx.getMerchantDisplay(),
        tx.getBaseAmount(),
        tx.getFlowKind(),
        tx.getCategory(),
        tx.isExcluded(),
        tx.isFxDegraded(),
        needsReview(tx));
  }
}
