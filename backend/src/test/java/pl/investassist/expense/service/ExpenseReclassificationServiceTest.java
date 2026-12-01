package pl.investassist.expense.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.expense.dto.request.ReclassifyExpensesRequest;
import pl.investassist.expense.dto.response.ReclassifyExpensesResponse;
import pl.investassist.expense.entity.ExpenseMerchantRule;
import pl.investassist.expense.entity.ExpenseStatement;
import pl.investassist.expense.entity.ExpenseTransaction;
import pl.investassist.expense.enums.ClassificationSource;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;
import pl.investassist.expense.enums.RuleMatchType;
import pl.investassist.expense.llm.LlmCategorySuggestion;

class ExpenseReclassificationServiceTest extends ExpenseServiceTestSupport {

  @Test
  void reclassifyTransactions_updatesEligibleRowsPreservesUserOverridesAndRespectsFilters() {
    stubUserPln();
    llmPort.enabled = true;
    UUID stmtA = UUID.randomUUID();
    UUID stmtB = UUID.randomUUID();

    ExpenseStatement statementA = new ExpenseStatement();
    statementA.setId(stmtA);
    when(statementRepository.findByIdAndUserId(stmtA, userId)).thenReturn(Optional.of(statementA));

    ExpenseTransaction outdatedZalando = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 5), "zalando", "Zalando", "zalando",
        "-300.00", FlowKind.EXPENSE, ExpenseCategory.SHOPPING);
    outdatedZalando.setStatementId(stmtA);
    outdatedZalando.setRawDescription("ZALANDO SE");

    ExpenseTransaction manualZalando = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 6), "zalando", "Zalando", "zalando",
        "-150.00", FlowKind.EXPENSE, ExpenseCategory.SHOPPING);
    manualZalando.setStatementId(stmtA);
    manualZalando.setRawDescription("ZALANDO SE");
    manualZalando.setClassificationSource(ClassificationSource.USER_OVERRIDE);

    ExpenseTransaction excludedTx = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 7), "zalando", "Zalando", "zalando",
        "-99.00", FlowKind.EXPENSE, ExpenseCategory.SHOPPING);
    excludedTx.setStatementId(stmtA);
    excludedTx.setRawDescription("ZALANDO SE");
    excludedTx.setExcluded(true);

    ExpenseTransaction unchangedBiedronka = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 8), "biedronka", "Biedronka", "biedronka",
        "-85.00", FlowKind.EXPENSE, ExpenseCategory.GROCERIES);
    unchangedBiedronka.setStatementId(stmtA);
    unchangedBiedronka.setRawDescription("BIEDRONKA");

    UUID unknownId = UUID.randomUUID();
    ExpenseTransaction unknownStudio = entityTx(
        unknownId, userId, LocalDate.of(2026, 10, 9), "unknown_studio", "Unknown Studio", "unknown studio",
        "-120.00", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);
    unknownStudio.setStatementId(stmtA);
    unknownStudio.setRawDescription("STUDIO FRYZJERSKIE XYZ");
    unknownStudio.setClassificationSource(ClassificationSource.FALLBACK);

    ExpenseTransaction outOfDateRange = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 9, 25), "orlen", "Orlen", "orlen",
        "-200.00", FlowKind.EXPENSE, ExpenseCategory.TRANSPORT);
    outOfDateRange.setStatementId(stmtA);
    outOfDateRange.setRawDescription("PKN ORLEN");

    ExpenseTransaction afterToDateRange = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 11, 1), "orlen", "Orlen", "orlen",
        "-210.00", FlowKind.EXPENSE, ExpenseCategory.TRANSPORT);
    afterToDateRange.setStatementId(stmtA);
    afterToDateRange.setRawDescription("PKN ORLEN");

    ExpenseTransaction otherStatement = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 10), "orlen", "Orlen", "orlen",
        "-200.00", FlowKind.EXPENSE, ExpenseCategory.TRANSPORT);
    otherStatement.setStatementId(stmtB);
    otherStatement.setRawDescription("PKN ORLEN");

    llmPort.suggestions = Map.of(
        unknownId.toString(),
        new LlmCategorySuggestion(
            ExpenseCategory.BEAUTY_CARE, FlowKind.EXPENSE, "Studio XYZ", new BigDecimal("0.91")));

    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of());
    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId)).thenReturn(List.of(
        outdatedZalando, manualZalando, excludedTx, unchangedBiedronka, unknownStudio,
        outOfDateRange, afterToDateRange, otherStatement));
    stubLatestRows();

    ReclassifyExpensesResponse response = reclassificationService.reclassifyTransactions(
        userId,
        new ReclassifyExpensesRequest(
            LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31), stmtA, false));

    assertThat(response.processedCount()).isEqualTo(3);
    assertThat(response.updatedCount()).isEqualTo(2);
    assertThat(response.aiUsed()).isTrue();
    assertThat(response.aiWarning()).isNull();

    assertThat(outdatedZalando.getCategory()).isEqualTo(ExpenseCategory.CLOTHING);
    assertThat(outdatedZalando.getClassificationSource()).isEqualTo(ClassificationSource.RULE_ENGINE);
    assertThat(unknownStudio.getCategory()).isEqualTo(ExpenseCategory.BEAUTY_CARE);
    assertThat(unknownStudio.getClassificationSource()).isEqualTo(ClassificationSource.LLM);
    assertThat(unknownStudio.getMerchantDisplay()).isEqualTo("Studio XYZ");

    assertThat(manualZalando.getCategory()).isEqualTo(ExpenseCategory.SHOPPING);
    assertThat(manualZalando.getClassificationSource()).isEqualTo(ClassificationSource.USER_OVERRIDE);
    assertThat(excludedTx.getCategory()).isEqualTo(ExpenseCategory.SHOPPING);
    assertThat(outOfDateRange.getCategory()).isEqualTo(ExpenseCategory.TRANSPORT);
    assertThat(afterToDateRange.getCategory()).isEqualTo(ExpenseCategory.TRANSPORT);
    assertThat(otherStatement.getCategory()).isEqualTo(ExpenseCategory.TRANSPORT);

    ArgumentCaptor<List<ExpenseTransaction>> savedCaptor = ArgumentCaptor.forClass(List.class);
    verify(transactionRepository).saveAll(savedCaptor.capture());
    assertThat(savedCaptor.getValue()).containsExactlyInAnyOrder(outdatedZalando, unknownStudio);
  }

  @Test
  void reclassifyTransactions_includesManualOverridesWhenRequestedHandlesEmptyAndRejectsForeignStatement() {
    stubUserPln();
    llmPort.enabled = true;
    llmPort.throwOnClassify = true;

    ExpenseTransaction manualOrlen = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 5), "orlen", "Orlen", "orlen",
        "-250.00", FlowKind.EXPENSE, ExpenseCategory.TRANSPORT);
    manualOrlen.setRawDescription("PKN ORLEN");
    manualOrlen.setClassificationSource(ClassificationSource.USER_OVERRIDE);

    ExpenseTransaction unknownTx = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 6), "tajemniczy_sklep", "Tajemniczy Sklep", "tajemniczy sklep",
        "-50.00", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);
    unknownTx.setRawDescription("TAJEMNICZY SKLEP QZX");
    unknownTx.setClassificationSource(ClassificationSource.FALLBACK);

    ExpenseTransaction manualUnknown = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 7), "tajemniczy_sklep_qzx", "Tajemniczy Sklep Qzx", "tajemniczy sklep qzx",
        "-180.00", FlowKind.EXPENSE, ExpenseCategory.CLOTHING);
    manualUnknown.setRawDescription("TAJEMNICZY SKLEP QZX");
    manualUnknown.setClassificationSource(ClassificationSource.USER_OVERRIDE);
    manualUnknown.setConfidence(new BigDecimal("1.00"));

    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of());
    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(manualOrlen, unknownTx, manualUnknown));
    stubLatestRows();

    ReclassifyExpensesResponse overrideRes = reclassificationService.reclassifyTransactions(
        userId, new ReclassifyExpensesRequest(null, null, null, true));

    assertThat(overrideRes.processedCount()).isEqualTo(3);
    assertThat(overrideRes.updatedCount()).isEqualTo(1);
    assertThat(overrideRes.aiUsed()).isFalse();
    assertThat(overrideRes.aiWarning()).isNotBlank();
    assertThat(manualOrlen.getCategory()).isEqualTo(ExpenseCategory.FUEL);
    assertThat(manualOrlen.getClassificationSource()).isEqualTo(ClassificationSource.RULE_ENGINE);
    assertThat(manualUnknown.getCategory()).isEqualTo(ExpenseCategory.CLOTHING);
    assertThat(manualUnknown.getFlowKind()).isEqualTo(FlowKind.EXPENSE);
    assertThat(manualUnknown.getClassificationSource()).isEqualTo(ClassificationSource.USER_OVERRIDE);
    assertThat(manualUnknown.getConfidence()).isEqualByComparingTo("1.00");

    ArgumentCaptor<List<ExpenseTransaction>> savedCaptor = ArgumentCaptor.forClass(List.class);
    verify(transactionRepository).saveAll(savedCaptor.capture());
    assertThat(savedCaptor.getValue()).containsExactly(manualOrlen);

    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId)).thenReturn(List.of());
    stubLatestRows();
    ReclassifyExpensesResponse emptyRes = reclassificationService.reclassifyTransactions(userId, null);
    assertThat(emptyRes.processedCount()).isZero();
    assertThat(emptyRes.updatedCount()).isZero();
    assertThat(emptyRes.aiUsed()).isFalse();

    UUID foreignStmt = UUID.randomUUID();
    when(statementRepository.findByIdAndUserId(foreignStmt, userId)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> reclassificationService.reclassifyTransactions(
        userId, new ReclassifyExpensesRequest(null, null, foreignStmt, false)))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void reclassifyTransactions_preservesPriorLlmClassificationWhenAiDisabledOrReturnsNoSuggestion() {
    stubUserPln();
    llmPort.enabled = false;

    ExpenseTransaction priorLlmWhenDisabled = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 11), "studio_xyz", "Studio XYZ", "studio xyz",
        "-120.00", FlowKind.EXPENSE, ExpenseCategory.BEAUTY_CARE);
    priorLlmWhenDisabled.setRawDescription("STUDIO FRYZJERSKIE XYZ");
    priorLlmWhenDisabled.setClassificationSource(ClassificationSource.LLM);
    priorLlmWhenDisabled.setConfidence(new BigDecimal("0.91"));

    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of());
    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(priorLlmWhenDisabled));
    stubLatestRows();

    ReclassifyExpensesResponse disabledRes = reclassificationService.reclassifyTransactions(userId, null);

    assertThat(disabledRes.processedCount()).isEqualTo(1);
    assertThat(disabledRes.updatedCount()).isZero();
    assertThat(disabledRes.aiUsed()).isFalse();
    assertThat(disabledRes.aiWarning()).isNull();
    assertThat(priorLlmWhenDisabled.getCategory()).isEqualTo(ExpenseCategory.BEAUTY_CARE);
    assertThat(priorLlmWhenDisabled.getFlowKind()).isEqualTo(FlowKind.EXPENSE);
    assertThat(priorLlmWhenDisabled.getClassificationSource()).isEqualTo(ClassificationSource.LLM);
    assertThat(priorLlmWhenDisabled.getConfidence()).isEqualByComparingTo("0.91");

    llmPort.enabled = true;
    llmPort.suggestions = Map.of();

    ExpenseTransaction priorLlmNoSuggestion = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 12), "atelier_xyz", "Atelier XYZ", "atelier xyz",
        "-150.00", FlowKind.EXPENSE, ExpenseCategory.GIFTS);
    priorLlmNoSuggestion.setRawDescription("ATELIER ARTYSTYCZNE XYZ");
    priorLlmNoSuggestion.setClassificationSource(ClassificationSource.LLM);
    priorLlmNoSuggestion.setConfidence(new BigDecimal("0.85"));

    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(priorLlmNoSuggestion));
    stubLatestRows();

    ReclassifyExpensesResponse noSuggestionRes = reclassificationService.reclassifyTransactions(userId, null);

    assertThat(noSuggestionRes.processedCount()).isEqualTo(1);
    assertThat(noSuggestionRes.updatedCount()).isZero();
    assertThat(noSuggestionRes.aiUsed()).isTrue();
    assertThat(noSuggestionRes.aiWarning()).isNull();
    assertThat(priorLlmNoSuggestion.getCategory()).isEqualTo(ExpenseCategory.GIFTS);
    assertThat(priorLlmNoSuggestion.getFlowKind()).isEqualTo(FlowKind.EXPENSE);
    assertThat(priorLlmNoSuggestion.getClassificationSource()).isEqualTo(ClassificationSource.LLM);
    assertThat(priorLlmNoSuggestion.getConfidence()).isEqualByComparingTo("0.85");

    verify(transactionRepository, never()).saveAll(any());
  }

  @Test
  void reclassifyTransactions_keepsCategoriesTheUserAppliedToMatchingTransactions() {
    stubUserPln();
    llmPort.enabled = true;

    ExpenseTransaction applied = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 5), "orlen", "Orlen", "orlen",
        "-250.00", FlowKind.EXPENSE, ExpenseCategory.GIFTS);
    applied.setRawDescription("PKN ORLEN");
    applied.setClassificationSource(ClassificationSource.USER_RULE);

    ExpenseTransaction appliedUnknown = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 6), "tajemniczy_sklep_qzx", "Tajemniczy Sklep Qzx",
        "tajemniczy sklep qzx", "-50.00", FlowKind.EXPENSE, ExpenseCategory.PETS);
    appliedUnknown.setRawDescription("TAJEMNICZY SKLEP QZX");
    appliedUnknown.setClassificationSource(ClassificationSource.USER_RULE);
    llmPort.suggestions = Map.of(
        appliedUnknown.getId().toString(),
        new LlmCategorySuggestion(
            ExpenseCategory.CLOTHING, FlowKind.EXPENSE, "Sklep", new BigDecimal("0.95")));

    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of());
    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(applied, appliedUnknown));
    stubLatestRows();

    ReclassifyExpensesResponse response = reclassificationService.reclassifyTransactions(userId, null);

    assertThat(response.updatedCount()).isZero();
    assertThat(applied.getCategory()).isEqualTo(ExpenseCategory.GIFTS);
    assertThat(appliedUnknown.getCategory()).isEqualTo(ExpenseCategory.PETS);
    verify(transactionRepository, never()).saveAll(any());
  }

  @Test
  void reclassifyTransactions_preservesManualOverrideOnUnknownMerchantWhenAiDisabled() {
    stubUserPln();
    llmPort.enabled = false;

    ExpenseTransaction manualOrlen = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 5), "orlen", "Orlen", "orlen",
        "-250.00", FlowKind.EXPENSE, ExpenseCategory.TRANSPORT);
    manualOrlen.setRawDescription("PKN ORLEN");
    manualOrlen.setClassificationSource(ClassificationSource.USER_OVERRIDE);

    ExpenseTransaction manualUnknown = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 7), "tajemniczy_sklep_qzx", "Tajemniczy Sklep Qzx", "tajemniczy sklep qzx",
        "-180.00", FlowKind.EXPENSE, ExpenseCategory.CLOTHING);
    manualUnknown.setRawDescription("TAJEMNICZY SKLEP QZX");
    manualUnknown.setClassificationSource(ClassificationSource.USER_OVERRIDE);
    manualUnknown.setConfidence(new BigDecimal("1.00"));

    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of());
    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(manualOrlen, manualUnknown));
    stubLatestRows();

    ReclassifyExpensesResponse response = reclassificationService.reclassifyTransactions(
        userId, new ReclassifyExpensesRequest(null, null, null, true));

    assertThat(response.processedCount()).isEqualTo(2);
    assertThat(response.updatedCount()).isEqualTo(1);
    assertThat(response.aiUsed()).isFalse();
    assertThat(response.aiWarning()).isNull();

    assertThat(manualOrlen.getCategory()).isEqualTo(ExpenseCategory.FUEL);
    assertThat(manualOrlen.getClassificationSource()).isEqualTo(ClassificationSource.RULE_ENGINE);

    assertThat(manualUnknown.getCategory()).isEqualTo(ExpenseCategory.CLOTHING);
    assertThat(manualUnknown.getFlowKind()).isEqualTo(FlowKind.EXPENSE);
    assertThat(manualUnknown.getClassificationSource()).isEqualTo(ClassificationSource.USER_OVERRIDE);
    assertThat(manualUnknown.getConfidence()).isEqualByComparingTo("1.00");

    ArgumentCaptor<List<ExpenseTransaction>> savedCaptor = ArgumentCaptor.forClass(List.class);
    verify(transactionRepository).saveAll(savedCaptor.capture());
    assertThat(savedCaptor.getValue()).containsExactly(manualOrlen);
  }

  @Test
  void reclassifyTransactions_preservesManualOverrideOnUnknownMerchantWhenAiReturnsNoSuggestion() {
    stubUserPln();
    llmPort.enabled = true;
    llmPort.suggestions = Map.of();

    ExpenseTransaction manualUnknown = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 7), "tajemniczy_sklep_qzx", "Tajemniczy Sklep Qzx", "tajemniczy sklep qzx",
        "-180.00", FlowKind.EXPENSE, ExpenseCategory.CLOTHING);
    manualUnknown.setRawDescription("TAJEMNICZY SKLEP QZX");
    manualUnknown.setClassificationSource(ClassificationSource.USER_OVERRIDE);
    manualUnknown.setConfidence(new BigDecimal("1.00"));

    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of());
    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(manualUnknown));
    stubLatestRows();

    ReclassifyExpensesResponse response = reclassificationService.reclassifyTransactions(
        userId, new ReclassifyExpensesRequest(null, null, null, true));

    assertThat(response.processedCount()).isEqualTo(1);
    assertThat(response.updatedCount()).isZero();
    assertThat(response.aiUsed()).isTrue();
    assertThat(response.aiWarning()).isNull();

    assertThat(manualUnknown.getCategory()).isEqualTo(ExpenseCategory.CLOTHING);
    assertThat(manualUnknown.getFlowKind()).isEqualTo(FlowKind.EXPENSE);
    assertThat(manualUnknown.getClassificationSource()).isEqualTo(ClassificationSource.USER_OVERRIDE);
    assertThat(manualUnknown.getConfidence()).isEqualByComparingTo("1.00");

    verify(transactionRepository, never()).saveAll(any());
  }

  @Test
  void reclassifyTransactions_appliesUserMerchantRulesAndOwnerSelfTransferDetection() {
    stubUserPln();
    llmPort.enabled = false;

    ExpenseMerchantRule empikRule = new ExpenseMerchantRule();
    empikRule.setUserId(userId);
    empikRule.setMatchType(RuleMatchType.MERCHANT);
    empikRule.setMatchKey("empik");
    empikRule.setDisplayLabel("Empik");
    empikRule.setCategory(ExpenseCategory.EDUCATION);
    empikRule.setFlowKind(FlowKind.EXPENSE);

    ExpenseTransaction empikTx = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 13), "empik", "Empik", "empik",
        "-89.00", FlowKind.EXPENSE, ExpenseCategory.SHOPPING);
    empikTx.setRawDescription("EMPIK 123 WARSZAWA");
    empikTx.setClassificationSource(ClassificationSource.RULE_ENGINE);

    ExpenseTransaction selfTransfer = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 14), "jan_kowalski", "Jan Kowalski", "jan kowalski",
        "-500.00", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);
    selfTransfer.setRawDescription("PRZELEW DO JAN KOWALSKI");
    selfTransfer.setClassificationSource(ClassificationSource.FALLBACK);

    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of(empikRule));
    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(empikTx, selfTransfer));
    stubLatestRows();

    ReclassifyExpensesResponse response = reclassificationService.reclassifyTransactions(userId, null);

    assertThat(response.processedCount()).isEqualTo(2);
    assertThat(response.updatedCount()).isEqualTo(2);
    assertThat(response.aiUsed()).isFalse();

    assertThat(empikTx.getCategory()).isEqualTo(ExpenseCategory.EDUCATION);
    assertThat(empikTx.getFlowKind()).isEqualTo(FlowKind.EXPENSE);
    assertThat(empikTx.getClassificationSource()).isEqualTo(ClassificationSource.USER_RULE);

    assertThat(selfTransfer.getCategory()).isEqualTo(ExpenseCategory.INTERNAL_TRANSFER);
    assertThat(selfTransfer.getFlowKind()).isEqualTo(FlowKind.INTERNAL_TRANSFER);
    assertThat(selfTransfer.getClassificationSource()).isEqualTo(ClassificationSource.RULE_ENGINE);

    ArgumentCaptor<List<ExpenseTransaction>> savedCaptor = ArgumentCaptor.forClass(List.class);
    verify(transactionRepository).saveAll(savedCaptor.capture());
    assertThat(savedCaptor.getValue()).containsExactlyInAnyOrder(empikTx, selfTransfer);
  }

  @Test
  void expenseTransaction_hasOptimisticLockVersionField() {
    boolean hasVersion = java.util.Arrays.stream(ExpenseTransaction.class.getDeclaredFields())
        .anyMatch(f -> f.isAnnotationPresent(jakarta.persistence.Version.class));
    assertThat(hasVersion).isTrue();
  }

  @Test
  void reclassifyTransactions_skipsRowsOverriddenConcurrentlyDuringLlmCall() {
    stubUserPln();
    llmPort.enabled = true;
    UUID txId = UUID.randomUUID();
    ExpenseTransaction staleSnapshot = entityTx(
        txId, userId, LocalDate.of(2026, 10, 9), "unknown_studio", "Unknown Studio", "unknown studio",
        "-120.00", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);
    staleSnapshot.setRawDescription("STUDIO FRYZJERSKIE XYZ");
    staleSnapshot.setClassificationSource(ClassificationSource.FALLBACK);

    ExpenseTransaction concurrentlyOverridden = entityTx(
        txId, userId, LocalDate.of(2026, 10, 9), "unknown_studio", "Unknown Studio", "unknown studio",
        "-120.00", FlowKind.EXPENSE, ExpenseCategory.GIFTS);
    concurrentlyOverridden.setRawDescription("STUDIO FRYZJERSKIE XYZ");
    concurrentlyOverridden.setClassificationSource(ClassificationSource.USER_OVERRIDE);

    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of());
    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(staleSnapshot));
    org.mockito.Mockito.lenient().when(transactionRepository.findAllById(anyCollection()))
        .thenReturn(List.of(concurrentlyOverridden));
    llmPort.suggestions = Map.of(
        txId.toString(),
        new LlmCategorySuggestion(ExpenseCategory.BEAUTY_CARE, FlowKind.EXPENSE, "Studio XYZ", new BigDecimal("0.91")));

    ReclassifyExpensesResponse res = reclassificationService.reclassifyTransactions(
        userId, new ReclassifyExpensesRequest(null, null, null, false));

    assertThat(res.updatedCount()).isZero();
    verify(transactionRepository, never()).saveAll(any());
  }

  @Test
  void reclassifyTransactions_skipsOnlyTheRowThatFailsItsVersionCheck() {
    stubUserPln();
    llmPort.enabled = true;
    org.springframework.transaction.PlatformTransactionManager txManager =
        org.mockito.Mockito.mock(org.springframework.transaction.PlatformTransactionManager.class);
    when(txManager.getTransaction(any()))
        .thenAnswer(inv -> new org.springframework.transaction.support.SimpleTransactionStatus());
    ExpenseReclassificationService transactional = new ExpenseReclassificationService(
        userRepository, statementRepository, transactionRepository, ruleRepository, classifier,
        txManager);

    List<ExpenseTransaction> rows = new java.util.ArrayList<>();
    Map<String, LlmCategorySuggestion> suggestions = new java.util.HashMap<>();
    for (String name : List.of("alpha", "beta")) {
      UUID id = UUID.randomUUID();
      ExpenseTransaction tx = entityTx(
          id, userId, LocalDate.of(2026, 10, 9), "unknown_" + name, name, name + " studio",
          "-120.00", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);
      tx.setRawDescription("STUDIO " + name.toUpperCase() + " XYZ");
      tx.setClassificationSource(ClassificationSource.FALLBACK);
      rows.add(tx);
      suggestions.put(id.toString(), new LlmCategorySuggestion(
          ExpenseCategory.BEAUTY_CARE, FlowKind.EXPENSE, name, new BigDecimal("0.91")));
    }
    llmPort.suggestions = suggestions;
    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of());
    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId)).thenReturn(rows);
    stubLatestRows();
    when(transactionRepository.save(rows.get(0)))
        .thenThrow(new org.springframework.dao.OptimisticLockingFailureException("stale"));

    ReclassifyExpensesResponse res = transactional.reclassifyTransactions(
        userId, new ReclassifyExpensesRequest(null, null, null, false));

    assertThat(res.updatedCount()).isEqualTo(1);
    verify(transactionRepository).save(rows.get(1));
    verify(txManager).rollback(any());
  }

  @Test
  void reclassifyTransactions_skipsRowsDeletedDuringLlmCall() {
    stubUserPln();
    llmPort.enabled = true;
    UUID txId = UUID.randomUUID();
    ExpenseTransaction deleted = entityTx(
        txId, userId, LocalDate.of(2026, 10, 9), "unknown_studio", "Unknown Studio", "unknown studio",
        "-120.00", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);
    deleted.setRawDescription("STUDIO FRYZJERSKIE XYZ");
    deleted.setClassificationSource(ClassificationSource.FALLBACK);
    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of());
    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(deleted));
    when(transactionRepository.findAllById(anyCollection())).thenReturn(List.of());
    llmPort.suggestions = Map.of(
        txId.toString(),
        new LlmCategorySuggestion(ExpenseCategory.BEAUTY_CARE, FlowKind.EXPENSE, "Studio XYZ", new BigDecimal("0.91")));

    ReclassifyExpensesResponse res = reclassificationService.reclassifyTransactions(
        userId, new ReclassifyExpensesRequest(null, null, null, false));

    assertThat(res.updatedCount()).isZero();
    verify(transactionRepository, never()).saveAll(any());
  }
}
