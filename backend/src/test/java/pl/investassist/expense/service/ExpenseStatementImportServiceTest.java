package pl.investassist.expense.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import pl.investassist.common.enums.Currency;
import pl.investassist.expense.dto.request.CommitStatementRequest;
import pl.investassist.expense.dto.request.CommitTransactionItem;
import pl.investassist.expense.dto.request.UpdateExpenseTransactionRequest;
import pl.investassist.expense.dto.response.ExpenseStatusResponse;
import pl.investassist.expense.dto.response.ExpenseTransactionResponse;
import pl.investassist.expense.dto.response.StatementPreviewResponse;
import pl.investassist.expense.dto.response.StatementSummaryResponse;
import pl.investassist.expense.entity.ExpenseMerchantRule;
import pl.investassist.expense.entity.ExpenseStatement;
import pl.investassist.expense.entity.ExpenseTransaction;
import pl.investassist.expense.enums.BankProfile;
import pl.investassist.expense.enums.ClassificationSource;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;
import pl.investassist.expense.enums.ReconciliationStatus;
import pl.investassist.expense.enums.RuleMatchType;
import pl.investassist.expense.enums.StatementFormat;
import pl.investassist.expense.parser.ParsedTransactionRow;
import pl.investassist.expense.parser.TransactionFingerprinter;

class ExpenseStatementImportServiceTest extends ExpenseServiceTestSupport {

  @Test
  void previewStatement_convertsFxFlagsUnsupportedCurrencyAndCountsDuplicates() {
    stubUserPln();
    marketDataPort.withFx("EUR", "PLN", "4.30");
    String csv = String.join("\n",
        "Date,Description,Amount,Currency",
        "2026-10-05,SPOTIFY,-10.00,EUR",
        "2026-10-06,TOKYO SHOP,-100.00,JPY"
    );
    MockMultipartFile file = new MockMultipartFile(
        "file", "multi.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));

    TransactionFingerprinter fpTool = new TransactionFingerprinter();
    String firstFp = fpTool.computeFingerprints(List.of(
        new ParsedTransactionRow(
            LocalDate.of(2026, 10, 5), LocalDate.of(2026, 10, 5), "SPOTIFY", new BigDecimal("-10.00"), "EUR"),
        new ParsedTransactionRow(
            LocalDate.of(2026, 10, 6), LocalDate.of(2026, 10, 6), "TOKYO SHOP", new BigDecimal("-100.00"), "JPY")
    )).get(0);

    when(transactionRepository.findExistingFingerprints(eq(userId), anyCollection()))
        .thenReturn(Set.of(firstFp));
    when(statementRepository.existsByUserIdAndFileHashSha256(eq(userId), any())).thenReturn(false);
    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of());

    StatementPreviewResponse preview =
        importService.previewStatement(userId, file, BankProfile.AUTO, false, "Multi");

    assertThat(preview.baseCurrency()).isEqualTo("PLN");
    assertThat(preview.duplicateCount()).isEqualTo(1);
    assertThat(preview.fxDegradedCount()).isEqualTo(1);
    assertThat(preview.transactions()).hasSize(2);

    assertThat(preview.transactions().get(0).baseAmount()).isEqualByComparingTo("-43.00");
    assertThat(preview.transactions().get(0).fxRate()).isEqualByComparingTo("4.30");
    assertThat(preview.transactions().get(0).fxDegraded()).isFalse();
    assertThat(preview.transactions().get(0).duplicate()).isTrue();

    assertThat(preview.transactions().get(1).fxDegraded()).isTrue();
    assertThat(preview.transactions().get(1).duplicate()).isFalse();
  }

  @Test
  void previewStatement_skipsZeroRowsAndSeparatesIdenticalPaymentsByAccount() {
    String csv = String.join("\n",
        "Numer rachunku;11 1111 1111 1111 1111 1111 1111",
        "Data;Opis;Kwota;Waluta",
        "2026-01-31;KIOSK;-10,00;PLN",
        "2026-01-31;CARD CHECK;0,00;PLN"
    );
    MockMultipartFile file = new MockMultipartFile(
        "file", "feb.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    ParsedTransactionRow kiosk = new ParsedTransactionRow(
        LocalDate.of(2026, 1, 31), LocalDate.of(2026, 1, 31), "KIOSK", new BigDecimal("-10.00"), "PLN");
    TransactionFingerprinter tool = new TransactionFingerprinter();
    String otherAccount = tool.computeFingerprints(List.of(kiosk), "22".repeat(13)).get(0);
    String withoutAccount = tool.computeFingerprints(List.of(kiosk)).get(0);
    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of());
    when(transactionRepository.findExistingFingerprints(eq(userId), anyCollection()))
        .thenReturn(Set.of(otherAccount));

    StatementPreviewResponse separate =
        importService.previewStatement(userId, file, BankProfile.AUTO, false, null);

    assertThat(separate.transactions()).hasSize(1);
    assertThat(separate.transactions().get(0).duplicate()).isFalse();

    when(transactionRepository.findExistingFingerprints(eq(userId), anyCollection()))
        .thenReturn(Set.of(withoutAccount));

    StatementPreviewResponse legacy =
        importService.previewStatement(userId, file, BankProfile.AUTO, false, null);

    assertThat(legacy.transactions().get(0).duplicate()).isTrue();
    assertThat(legacy.transactions().get(0).fingerprint()).isEqualTo(withoutAccount);
  }

  @Test
  void previewStatement_throwsNoTransactionsForHeaderOnlyCsvAndUnparseablePdf() {
    String headerOnlyCsv = "#Data operacji;#Opis operacji;#Kwota;#Saldo po operacji\n";
    MockMultipartFile csvFile = new MockMultipartFile(
        "file", "empty_rows.csv", "text/csv", headerOnlyCsv.getBytes(StandardCharsets.UTF_8));

    assertThatThrownBy(() -> importService.previewStatement(
        userId, csvFile, BankProfile.AUTO, false, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("error.expense_no_transactions");

    byte[] unparseablePdf = buildMinimalPdf14(List.of(
        "Opening balance: 100.00 PLN",
        "Account summary without parseable transaction lines"
    ));
    MockMultipartFile pdfFile = new MockMultipartFile(
        "file", "unparseable.pdf", "application/pdf", unparseablePdf);

    assertThatThrownBy(() -> importService.previewStatement(
        userId, pdfFile, BankProfile.AUTO, true, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("error.expense_no_transactions");
  }

  @Test
  void commitStatement_skipsDuplicateFingerprintsAndSavesPhraseRuleForGatewaysInSingleBatch() {
    when(transactionRepository.findExistingFingerprints(eq(userId), anyCollection()))
        .thenReturn(Set.of("fp-existing"));
    when(statementRepository.save(any(ExpenseStatement.class))).thenAnswer(inv -> {
      ExpenseStatement st = inv.getArgument(0);
      st.setId(UUID.randomUUID());
      return st;
    });

    LocalDate txDate = LocalDate.of(2026, 10, 8);
    CommitTransactionItem existing = commitItem("fp-existing", "biedronka", "Biedronka", null, "-50.00", ExpenseCategory.GROCERIES, false);
    CommitTransactionItem gatewayNew = commitItem("fp-new", "payu", "Kurs angielskiego", "kurs angielskiego", "-300.00", ExpenseCategory.EDUCATION, true);
    CommitTransactionItem batchDup = commitItem("fp-new", "payu", "Kurs angielskiego", "kurs angielskiego", "-300.00", ExpenseCategory.EDUCATION, false);

    CommitStatementRequest request = new CommitStatementRequest(
        "oct.csv",
        "hash-1",
        StatementFormat.CSV,
        BankProfile.MBANK,
        "Main",
        "PLN",
        txDate,
        txDate,
        new BigDecimal("1000.00"),
        new BigDecimal("700.00"),
        BigDecimal.ZERO,
        new BigDecimal("300.00"),
        ReconciliationStatus.VERIFIED,
        BigDecimal.ZERO,
        List.of(existing, gatewayNew, batchDup));

    StatementSummaryResponse summary = importService.commitStatement(userId, request);

    assertThat(summary.savedCount()).isEqualTo(1);
    assertThat(summary.skippedDuplicates()).isEqualTo(2);

    ArgumentCaptor<List<ExpenseTransaction>> txCaptor = ArgumentCaptor.forClass(List.class);
    verify(transactionRepository).saveAll(txCaptor.capture());
    assertThat(txCaptor.getValue()).hasSize(1);
    assertThat(txCaptor.getValue().get(0).getFingerprint()).isEqualTo("fp-new");

    verify(ruleRepository).upsertRule(
        any(UUID.class),
        eq(userId),
        eq("PHRASE"),
        eq("kurs angielskiego"),
        eq("Kurs angielskiego"),
        eq("EDUCATION"),
        eq("EXPENSE"),
        eq("USER_OVERRIDE"));
    verify(ruleRepository, never()).saveAll(any());
    verify(ruleRepository, never()).save(any());
  }

  @Test
  void getStatus_reflectsLlmConfiguration() {
    stubUserPln();
    llmPort.enabled = true;

    ExpenseStatusResponse status = importService.getStatus(userId);
    assertThat(status.aiEnabled()).isTrue();
    assertThat(status.aiProvider()).isEqualTo("ollama");
    assertThat(status.aiModel()).isEqualTo("tev1:4b");
    assertThat(status.baseCurrency()).isEqualTo("PLN");
  }

  @Test
  void commitStatement_resolvesPositiveConsumptionCategoryAsRefundAndRejectsSignIncompatibleFlows() {
    when(transactionRepository.findExistingFingerprints(eq(userId), anyCollection())).thenReturn(Set.of());
    when(statementRepository.save(any(ExpenseStatement.class))).thenAnswer(inv -> {
      ExpenseStatement st = inv.getArgument(0);
      st.setId(UUID.randomUUID());
      return st;
    });

    LocalDate txDate = LocalDate.of(2026, 10, 8);
    CommitTransactionItem positiveShoppingOmittedFlow = new CommitTransactionItem(
        txDate, txDate, "PAYU ZWROT", "payu", "Zwrot", "zwrot",
        new BigDecimal("450.00"), "PLN", new BigDecimal("450.00"), "PLN", BigDecimal.ONE, false,
        null, ExpenseCategory.SHOPPING, ClassificationSource.USER_OVERRIDE, BigDecimal.ONE,
        "fp-pos-shopping", false, false, null);

    CommitStatementRequest validRequest = new CommitStatementRequest(
        "oct.csv", "hash-valid", StatementFormat.CSV, BankProfile.GENERIC, null, "PLN",
        txDate, txDate, null, null, new BigDecimal("450.00"), BigDecimal.ZERO,
        ReconciliationStatus.UNAVAILABLE, null, List.of(positiveShoppingOmittedFlow));

    importService.commitStatement(userId, validRequest);

    ArgumentCaptor<List<ExpenseTransaction>> txCaptor = ArgumentCaptor.forClass(List.class);
    verify(transactionRepository).saveAll(txCaptor.capture());
    assertThat(txCaptor.getValue()).hasSize(1);
    assertThat(txCaptor.getValue().get(0).getCategory()).isEqualTo(ExpenseCategory.SHOPPING);
    assertThat(txCaptor.getValue().get(0).getFlowKind()).isEqualTo(FlowKind.REFUND);

    CommitTransactionItem positiveExpenseFlow = new CommitTransactionItem(
        txDate, txDate, "PAYU ZWROT", "payu", "Zwrot", "zwrot",
        new BigDecimal("450.00"), "PLN", new BigDecimal("450.00"), "PLN", BigDecimal.ONE, false,
        FlowKind.EXPENSE, ExpenseCategory.SHOPPING, ClassificationSource.USER_OVERRIDE, BigDecimal.ONE,
        "fp-bad-pos", false, false, null);

    assertThatThrownBy(() -> importService.commitStatement(
        userId,
        new CommitStatementRequest(
            "bad.csv", "hash-bad-1", StatementFormat.CSV, BankProfile.GENERIC, null, "PLN",
            txDate, txDate, null, null, null, null, ReconciliationStatus.UNAVAILABLE, null,
            List.of(positiveExpenseFlow))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("error.bad_request");

    CommitTransactionItem negativeIncomeFlow = commitItem(
        "fp-bad-neg", "sklep", "Sklep", null, "-500.00", ExpenseCategory.INCOME, false);

    assertThatThrownBy(() -> importService.commitStatement(
        userId,
        new CommitStatementRequest(
            "bad2.csv", "hash-bad-2", StatementFormat.CSV, BankProfile.GENERIC, null, "PLN",
            txDate, txDate, null, null, null, null, ReconciliationStatus.UNAVAILABLE, null,
            List.of(negativeIncomeFlow))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("error.bad_request");
  }

  @Test
  void updateTransactionAndCommit_keepConsumptionRuleFlowAsExpenseWhenSavingRefundWithRememberRule() {
    ExpenseMerchantRule existingRule = new ExpenseMerchantRule();
    existingRule.setUserId(userId);
    existingRule.setMatchType(RuleMatchType.MERCHANT);
    existingRule.setMatchKey("sklep_alfa");
    existingRule.setDisplayLabel("Sklep Alfa");
    existingRule.setCategory(ExpenseCategory.SHOPPING);
    existingRule.setFlowKind(FlowKind.EXPENSE);
    existingRule.setSource(ClassificationSource.USER_OVERRIDE.name());
    existingRule.setHitCount(1);

    UUID refundId = UUID.randomUUID();
    ExpenseTransaction refundTx = entityTx(
        refundId, userId, LocalDate.of(2026, 10, 6), "sklep_alfa", "Sklep Alfa", null,
        "200.00", FlowKind.REFUND, ExpenseCategory.REFUND);

    when(transactionRepository.findByIdAndUserId(refundId, userId)).thenReturn(Optional.of(refundTx));
    when(transactionRepository.save(any(ExpenseTransaction.class))).thenAnswer(inv -> inv.getArgument(0));

    ExpenseTransactionResponse updated = transactionService.updateTransaction(
        userId,
        refundId,
        new UpdateExpenseTransactionRequest(ExpenseCategory.SHOPPING, null, false, null, true, false));

    assertThat(updated.category()).isEqualTo(ExpenseCategory.SHOPPING);
    assertThat(updated.flowKind()).isEqualTo(FlowKind.REFUND);
    assertThat(existingRule.getFlowKind()).isEqualTo(FlowKind.EXPENSE);
    assertThat(existingRule.getCategory()).isEqualTo(ExpenseCategory.SHOPPING);

    stubUserPln();
    String csv = String.join("\n",
        "Data;Opis;Kwota;Waluta",
        "2026-10-10;SKLEP ALFA;-300,00;PLN",
        "2026-10-12;SKLEP ALFA ZWROT;100,00;PLN"
    );
    MockMultipartFile file = new MockMultipartFile(
        "file", "next.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    when(transactionRepository.findExistingFingerprints(eq(userId), anyCollection())).thenReturn(Set.of());
    when(statementRepository.existsByUserIdAndFileHashSha256(eq(userId), any())).thenReturn(false);
    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of(existingRule));

    StatementPreviewResponse preview =
        importService.previewStatement(userId, file, BankProfile.AUTO, false, null);

    assertThat(preview.transactions()).hasSize(2);
    assertThat(preview.transactions().get(0).category()).isEqualTo(ExpenseCategory.SHOPPING);
    assertThat(preview.transactions().get(0).flowKind()).isEqualTo(FlowKind.EXPENSE);
    assertThat(preview.transactions().get(0).classificationSource()).isEqualTo(ClassificationSource.USER_RULE);
    assertThat(preview.transactions().get(0).needsReview()).isFalse();

    assertThat(preview.transactions().get(1).category()).isEqualTo(ExpenseCategory.REFUND);
    assertThat(preview.transactions().get(1).flowKind()).isEqualTo(FlowKind.REFUND);
    assertThat(preview.transactions().get(1).classificationSource()).isEqualTo(ClassificationSource.RULE_ENGINE);

    when(statementRepository.save(any(ExpenseStatement.class))).thenAnswer(inv -> {
      ExpenseStatement st = inv.getArgument(0);
      st.setId(UUID.randomUUID());
      return st;
    });

    LocalDate txDate = LocalDate.of(2026, 10, 14);
    CommitTransactionItem newConsumptionRefund = new CommitTransactionItem(
        txDate, txDate, "NOWY BUTIK ZWROT", "nowy_butik", "Nowy Butik", null,
        new BigDecimal("100.00"), "PLN", new BigDecimal("100.00"), "PLN", BigDecimal.ONE, false,
        null, ExpenseCategory.SHOPPING, ClassificationSource.USER_OVERRIDE, BigDecimal.ONE,
        "fp-new-butik-refund", false, true, null);
    CommitTransactionItem plainRefundRuleIgnored = new CommitTransactionItem(
        txDate, txDate, "SKLEP BETA ZWROT", "sklep_beta", "Sklep Beta", null,
        new BigDecimal("50.00"), "PLN", new BigDecimal("50.00"), "PLN", BigDecimal.ONE, false,
        FlowKind.REFUND, ExpenseCategory.REFUND, ClassificationSource.USER_OVERRIDE, BigDecimal.ONE,
        "fp-plain-refund", false, true, null);

    importService.commitStatement(
        userId,
        new CommitStatementRequest(
            "refunds.csv", "hash-refunds", StatementFormat.CSV, BankProfile.GENERIC, null, "PLN",
            txDate, txDate, null, null, new BigDecimal("150.00"), BigDecimal.ZERO,
            ReconciliationStatus.UNAVAILABLE, null, List.of(newConsumptionRefund, plainRefundRuleIgnored)));

    verify(ruleRepository).upsertRule(
        any(UUID.class),
        eq(userId),
        eq("MERCHANT"),
        eq("sklep_alfa"),
        eq("Sklep Alfa"),
        eq("SHOPPING"),
        eq("EXPENSE"),
        eq("USER_OVERRIDE"));
    verify(ruleRepository).upsertRule(
        any(UUID.class),
        eq(userId),
        eq("MERCHANT"),
        eq("nowy_butik"),
        eq("Nowy Butik"),
        eq("SHOPPING"),
        eq("EXPENSE"),
        eq("USER_OVERRIDE"));
    verify(ruleRepository, never()).upsertRule(
        any(), any(), any(), eq("sklep_beta"), any(), any(), any(), any());
    verify(ruleRepository, never()).save(any());
    verify(ruleRepository, never()).saveAll(any());
  }

  @Test
  void previewStatement_appliesPersistedUserRulesAndMarksFxDegradedWhenMarketDataThrows() {
    stubUserPln();
    marketDataPort.throwOnFx = true;

    ExpenseMerchantRule persistedRule = new ExpenseMerchantRule();
    persistedRule.setUserId(userId);
    persistedRule.setMatchType(RuleMatchType.MERCHANT);
    persistedRule.setMatchKey("lokalny_warzywniak");
    persistedRule.setDisplayLabel("Lokalny Warzywniak");
    persistedRule.setCategory(ExpenseCategory.GROCERIES);
    persistedRule.setFlowKind(FlowKind.EXPENSE);
    persistedRule.setSource(ClassificationSource.USER_OVERRIDE.name());
    persistedRule.setHitCount(3);

    String csv = String.join("\n",
        "Data;Opis;Kwota;Waluta",
        "2026-10-05;LOKALNY WARZYWNIAK;-45,00;EUR"
    );
    MockMultipartFile file = new MockMultipartFile(
        "file", "fx_fail.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));

    when(transactionRepository.findExistingFingerprints(eq(userId), anyCollection())).thenReturn(Set.of());
    when(statementRepository.existsByUserIdAndFileHashSha256(eq(userId), any())).thenReturn(false);
    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of(persistedRule));

    StatementPreviewResponse preview =
        importService.previewStatement(userId, file, BankProfile.AUTO, false, null);

    assertThat(preview.fxDegradedCount()).isEqualTo(1);
    assertThat(preview.needsReviewCount()).isZero();
    assertThat(preview.transactions()).hasSize(1);
    assertThat(preview.transactions().get(0).category()).isEqualTo(ExpenseCategory.GROCERIES);
    assertThat(preview.transactions().get(0).flowKind()).isEqualTo(FlowKind.EXPENSE);
    assertThat(preview.transactions().get(0).classificationSource()).isEqualTo(ClassificationSource.USER_RULE);
    assertThat(preview.transactions().get(0).needsReview()).isFalse();
    assertThat(preview.transactions().get(0).fxDegraded()).isTrue();
    assertThat(preview.transactions().get(0).baseAmount()).isEqualByComparingTo("-45.00");

    UUID txId = UUID.randomUUID();
    ExpenseTransaction tx = entityTx(
        txId, userId, LocalDate.of(2026, 10, 5), "lokalny_warzywniak", "Lokalny Warzywniak", null,
        "-45.00", FlowKind.EXPENSE, ExpenseCategory.GROCERIES);
    when(transactionRepository.findByIdAndUserId(txId, userId)).thenReturn(Optional.of(tx));
    when(transactionRepository.save(any(ExpenseTransaction.class))).thenAnswer(inv -> inv.getArgument(0));

    transactionService.updateTransaction(
        userId,
        txId,
        new UpdateExpenseTransactionRequest(ExpenseCategory.HEALTH, FlowKind.EXPENSE, false, null, true, false));

    verify(ruleRepository).upsertRule(
        any(UUID.class),
        eq(userId),
        eq("MERCHANT"),
        eq("lokalny_warzywniak"),
        eq("Lokalny Warzywniak"),
        eq("HEALTH"),
        eq("EXPENSE"),
        eq("USER_OVERRIDE"));
  }

  @Test
  void previewStatement_forwardsOwnerFullNameForSelfTransferDetectionAndLlmContext() {
    stubUserPln();
    llmPort.enabled = true;

    String csv = String.join("\n",
        "Data;Opis;Kwota;Waluta",
        "2026-10-10;Jan Kowalski ., /OPF/AN/PL00102030400000000000000000/Jan Kowalski/1/.PL/Przelew na telefon BLIK;100,00;PLN",
        "2026-10-11;JAN SKLEP SPOZYWCZY;-40,00;PLN",
        "2026-10-12;NIEZNANY PUNKT XYZ;-75,00;PLN"
    );
    MockMultipartFile file = new MockMultipartFile(
        "file", "mbank_self.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));

    when(transactionRepository.findExistingFingerprints(eq(userId), anyCollection())).thenReturn(Set.of());
    when(statementRepository.existsByUserIdAndFileHashSha256(eq(userId), any())).thenReturn(false);
    when(ruleRepository.findAllByUserIdOrderByUpdatedAtDesc(userId)).thenReturn(List.of());

    StatementPreviewResponse preview =
        importService.previewStatement(userId, file, BankProfile.AUTO, true, null);

    assertThat(preview.transactions()).hasSize(3);

    assertThat(preview.transactions().get(0).flowKind()).isEqualTo(FlowKind.INTERNAL_TRANSFER);
    assertThat(preview.transactions().get(0).category()).isEqualTo(ExpenseCategory.INTERNAL_TRANSFER);
    assertThat(preview.transactions().get(0).classificationSource()).isEqualTo(ClassificationSource.RULE_ENGINE);
    assertThat(preview.transactions().get(0).needsReview()).isFalse();

    assertThat(preview.transactions().get(1).flowKind()).isEqualTo(FlowKind.EXPENSE);
    assertThat(preview.transactions().get(1).category()).isEqualTo(ExpenseCategory.GROCERIES);

    assertThat(llmPort.capturedContext).isNotNull();
    assertThat(llmPort.capturedContext.accountOwnerName()).isEqualTo("Jan Kowalski");
  }

  @Test
  void commitStatementRequest_limitsTransactionCountAndDescriptionLength() {
    CommitTransactionItem tooLong = new CommitTransactionItem(
        LocalDate.of(2026, 10, 8), null, "x".repeat(2001), "shop", "Shop", null,
        new BigDecimal("-1.00"), "PLN", new BigDecimal("-1.00"), "PLN", BigDecimal.ONE, false,
        FlowKind.EXPENSE, ExpenseCategory.GROCERIES, ClassificationSource.RULE_ENGINE, BigDecimal.ONE,
        "fp", false, false, null);
    CommitStatementRequest request = new CommitStatementRequest(
        "a.csv", "hash", StatementFormat.CSV, BankProfile.GENERIC, null, "PLN",
        null, null, null, null, null, null, ReconciliationStatus.UNAVAILABLE, null,
        java.util.Collections.nCopies(5001, tooLong));

    try (var factory = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
      assertThat(factory.getValidator().validate(request))
          .extracting(violation -> violation.getPropertyPath().toString())
          .contains("transactions", "transactions[0].rawDescription");
    }
  }

  @Test
  void commitStatement_rejectsMismatchedBaseAmountOrNonPositiveFxRateAndIsIdempotentOnDuplicate() {
    org.mockito.Mockito.lenient().when(statementRepository.save(any(ExpenseStatement.class))).thenAnswer(inv -> {
      ExpenseStatement st = inv.getArgument(0);
      st.setId(UUID.randomUUID());
      return st;
    });
    LocalDate txDate = LocalDate.of(2026, 10, 8);
    CommitTransactionItem mismatchedSign = new CommitTransactionItem(
        txDate, txDate, "BIEDRONKA", "biedronka", "Biedronka", null,
        new BigDecimal("-50.00"), "PLN", new BigDecimal("50.00"), "PLN", BigDecimal.ONE, false,
        FlowKind.EXPENSE, ExpenseCategory.GROCERIES, ClassificationSource.RULE_ENGINE, BigDecimal.ONE,
        "fp-mismatch", false, false, null);

    assertThatThrownBy(() -> importService.commitStatement(
        userId,
        new CommitStatementRequest(
            "bad.csv", "hash-mismatch", StatementFormat.CSV, BankProfile.GENERIC, null, "PLN",
            txDate, txDate, null, null, null, null, ReconciliationStatus.UNAVAILABLE, null,
            List.of(mismatchedSign))))
        .isInstanceOf(IllegalArgumentException.class);

    CommitTransactionItem zeroFx = new CommitTransactionItem(
        txDate, txDate, "BIEDRONKA", "biedronka", "Biedronka", null,
        new BigDecimal("-50.00"), "EUR", new BigDecimal("-200.00"), "PLN", BigDecimal.ZERO, false,
        FlowKind.EXPENSE, ExpenseCategory.GROCERIES, ClassificationSource.RULE_ENGINE, BigDecimal.ONE,
        "fp-zero-fx", false, false, null);

    assertThatThrownBy(() -> importService.commitStatement(
        userId,
        new CommitStatementRequest(
            "bad2.csv", "hash-zero-fx", StatementFormat.CSV, BankProfile.GENERIC, null, "EUR",
            txDate, txDate, null, null, null, null, ReconciliationStatus.UNAVAILABLE, null,
            List.of(zeroFx))))
        .isInstanceOf(IllegalArgumentException.class);

    CommitTransactionItem dupItem = commitItem(
        "fp-dup-1", "biedronka", "Biedronka", null, "-50.00", ExpenseCategory.GROCERIES, false);
    when(transactionRepository.findExistingFingerprints(eq(userId), anyCollection()))
        .thenReturn(Set.of("fp-dup-1"));
    UUID existingStatementId = UUID.randomUUID();
    ExpenseStatement persistedStatement = new ExpenseStatement();
    persistedStatement.setId(existingStatementId);
    persistedStatement.setUserId(userId);
    persistedStatement.setFileName("dup.csv");
    persistedStatement.setFormat(StatementFormat.CSV);
    persistedStatement.setBankProfile(BankProfile.GENERIC);
    persistedStatement.setAccountLabel("Main PLN");
    persistedStatement.setCurrency("PLN");
    persistedStatement.setPeriodStart(txDate);
    persistedStatement.setPeriodEnd(txDate);
    persistedStatement.setReconciliationStatus(ReconciliationStatus.UNAVAILABLE);
    persistedStatement.setReconciliationDelta(BigDecimal.ZERO);
    persistedStatement.setCreatedAt(java.time.LocalDateTime.of(2026, 10, 8, 9, 30));
    when(statementRepository.findFirstByUserIdAndFileHashSha256OrderByCreatedAtDesc(userId, "hash-dup"))
        .thenReturn(Optional.of(persistedStatement));

    StatementSummaryResponse dupSummary = importService.commitStatement(
        userId,
        new CommitStatementRequest(
            "dup.csv", "hash-dup", StatementFormat.CSV, BankProfile.GENERIC, null, "PLN",
            txDate, txDate, null, null, null, new BigDecimal("50.00"), ReconciliationStatus.UNAVAILABLE, null,
            List.of(dupItem)));

    assertThat(dupSummary.id()).isEqualTo(existingStatementId);
    assertThat(dupSummary.accountLabel()).isEqualTo("Main PLN");
    assertThat(dupSummary.savedCount()).isZero();
    assertThat(dupSummary.skippedDuplicates()).isEqualTo(1);
    verify(statementRepository, never()).save(any());
  }

  @Test
  @SuppressWarnings("unchecked")
  void commitStatement_chunksExistingFingerprintLookupsIntoAtMostThousandItemBatches() {
    when(statementRepository.save(any(ExpenseStatement.class))).thenAnswer(inv -> {
      ExpenseStatement st = inv.getArgument(0);
      st.setId(UUID.randomUUID());
      return st;
    });
    when(transactionRepository.findExistingFingerprints(eq(userId), anyCollection()))
        .thenReturn(Set.of());

    int totalItems = 2050;
    List<CommitTransactionItem> items = new ArrayList<>(totalItems);
    for (int i = 0; i < totalItems; i++) {
      items.add(commitItem(
          "fp-chunk-" + i,
          "biedronka",
          "Biedronka",
          null,
          "-10.00",
          ExpenseCategory.GROCERIES,
          false));
    }

    LocalDate txDate = LocalDate.of(2026, 10, 8);
    StatementSummaryResponse summary = importService.commitStatement(
        userId,
        new CommitStatementRequest(
            "large.csv", "hash-large", StatementFormat.CSV, BankProfile.GENERIC, null, "PLN",
            txDate, txDate, null, null, null, null, ReconciliationStatus.UNAVAILABLE, null, items));

    assertThat(summary.savedCount()).isEqualTo(totalItems);

    ArgumentCaptor<Collection<String>> chunkCaptor = ArgumentCaptor.forClass(Collection.class);
    verify(transactionRepository, org.mockito.Mockito.times(3))
        .findExistingFingerprints(eq(userId), chunkCaptor.capture());
    assertThat(chunkCaptor.getAllValues())
        .extracting(Collection::size)
        .containsExactly(1000, 1000, 50);
  }
}
