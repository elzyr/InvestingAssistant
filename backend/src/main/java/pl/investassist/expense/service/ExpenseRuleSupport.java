package pl.investassist.expense.service;

import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;
import pl.investassist.auth.entity.User;
import pl.investassist.auth.repository.UserRepository;
import pl.investassist.common.enums.Currency;
import pl.investassist.expense.ExpenseSupport;
import pl.investassist.expense.classifier.MerchantNormalizer;
import pl.investassist.expense.dto.response.ExpenseTransactionResponse;
import pl.investassist.expense.dto.response.MerchantRuleResponse;
import pl.investassist.expense.dto.response.StatementSummaryResponse;
import pl.investassist.expense.entity.ExpenseMerchantRule;
import pl.investassist.expense.entity.ExpenseStatement;
import pl.investassist.expense.entity.ExpenseTransaction;
import pl.investassist.expense.enums.ClassificationSource;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;
import pl.investassist.expense.enums.RuleMatchType;
import pl.investassist.expense.repository.ExpenseMerchantRuleRepository;

final class ExpenseRuleSupport {

  private ExpenseRuleSupport() {}

  static void persistLearnedRule(
      ExpenseMerchantRuleRepository ruleRepository,
      UUID userId,
      RuleTarget target,
      ExpenseCategory category,
      FlowKind flowKind) {
    if (target == null || !isLearnable(category, flowKind)) {
      return;
    }
    FlowKind ruleFlowKind = flowKind == FlowKind.REFUND ? category.defaultFlowKind() : flowKind;
    ruleRepository.upsertRule(
        UUID.randomUUID(),
        userId,
        target.matchType().name(),
        truncate(target.matchKey(), 160),
        truncate(target.displayLabel(), 160),
        category.name(),
        ruleFlowKind.name(),
        ClassificationSource.USER_OVERRIDE.name());
  }

  static boolean isLearnable(ExpenseCategory category, FlowKind flowKind) {
    return category != null && flowKind != null
        && (flowKind != FlowKind.REFUND || category.isConsumption());
  }

  static RuleTarget resolveRuleTarget(
      String merchantKey, String phraseKey, String merchantDisplay) {
    String cleanMerchant = merchantKey != null ? merchantKey.trim().toLowerCase(Locale.ROOT) : "";
    String cleanPhrase = phraseKey != null ? phraseKey.trim().toLowerCase(Locale.ROOT) : "";
    String display = merchantDisplay != null && !merchantDisplay.isBlank()
        ? merchantDisplay.trim()
        : (!cleanPhrase.isEmpty() ? cleanPhrase : cleanMerchant);

    if (MerchantNormalizer.isGatewayKey(cleanMerchant)) {
      if (!cleanPhrase.isEmpty() && !MerchantNormalizer.isGatewayKey(cleanPhrase)) {
        return new RuleTarget(RuleMatchType.PHRASE, cleanPhrase, display);
      }
      return null;
    }
    if (!cleanMerchant.isEmpty() && !cleanMerchant.equals("unknown")) {
      return new RuleTarget(RuleMatchType.MERCHANT, cleanMerchant, display);
    }
    if (!cleanPhrase.isEmpty() && !MerchantNormalizer.isGatewayKey(cleanPhrase)) {
      return new RuleTarget(RuleMatchType.PHRASE, cleanPhrase, display);
    }
    return null;
  }

  static String resolveBaseCurrency(UserRepository userRepository, UUID userId) {
    return userRepository.findById(userId)
        .map(User::getBaseCurrency)
        .map(Enum::name)
        .orElse(Currency.PLN.name());
  }

  static String resolveOwnerName(User user) {
    if (user == null) {
      return null;
    }
    String first = user.getFirstName() != null ? user.getFirstName().trim() : "";
    String last = user.getLastName() != null ? user.getLastName().trim() : "";
    if (first.isEmpty() && last.isEmpty()) {
      return null;
    }
    if (first.isEmpty()) {
      return last;
    }
    if (last.isEmpty()) {
      return first;
    }
    return first + " " + last;
  }

  static boolean needsReview(ExpenseTransaction tx) {
    return ExpenseSupport.needsReview(
        tx.getCategory(), tx.getClassificationSource(), tx.getConfidence());
  }

  static String analyticsMerchantKey(ExpenseTransaction tx) {
    String merchantKey = tx.getMerchantKey() != null
        ? tx.getMerchantKey().trim().toLowerCase(Locale.ROOT)
        : "";
    String phraseKey = tx.getPhraseKey() != null
        ? tx.getPhraseKey().trim().toLowerCase(Locale.ROOT)
        : "";
    if (MerchantNormalizer.isGatewayKey(merchantKey) && !phraseKey.isEmpty()) {
      return merchantKey + ":" + phraseKey;
    }
    return merchantKey;
  }

  static StatementSummaryResponse toStatementSummary(ExpenseStatement st) {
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
        st.getParsedCount(),
        st.getSkippedDuplicates(),
        st.getCreatedAt() != null ? st.getCreatedAt().toInstant(ZoneOffset.UTC) : null);
  }

  static ExpenseTransactionResponse toTransactionResponse(
      ExpenseTransaction tx, boolean isRecurring) {
    return new ExpenseTransactionResponse(
        tx.getId(),
        tx.getStatementId(),
        tx.getTxDate(),
        tx.getBookingDate(),
        tx.getRawDescription(),
        tx.getMerchantKey(),
        tx.getMerchantDisplay(),
        tx.getPhraseKey(),
        tx.getAmount(),
        tx.getCurrency(),
        tx.getBaseAmount(),
        tx.getBaseCurrency(),
        tx.getFxRate(),
        tx.isFxDegraded(),
        tx.getFlowKind(),
        tx.getCategory(),
        tx.getClassificationSource(),
        tx.getConfidence(),
        needsReview(tx),
        isRecurring,
        tx.isExcluded(),
        tx.getUserNote());
  }

  static MerchantRuleResponse toRuleResponse(ExpenseMerchantRule rule) {
    return new MerchantRuleResponse(
        rule.getId(),
        rule.getMatchType(),
        rule.getMatchKey(),
        rule.getDisplayLabel(),
        rule.getCategory(),
        rule.getFlowKind(),
        rule.getSource(),
        rule.getHitCount(),
        rule.getUpdatedAt() != null ? rule.getUpdatedAt().toInstant(ZoneOffset.UTC) : null);
  }

  static String truncate(String val, int max) {
    if (val == null) {
      return null;
    }
    String trimmed = val.trim();
    return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
  }

  record RuleTarget(RuleMatchType matchType, String matchKey, String displayLabel) {}
}
