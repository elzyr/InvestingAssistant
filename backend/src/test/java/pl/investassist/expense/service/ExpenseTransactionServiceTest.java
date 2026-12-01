package pl.investassist.expense.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.expense.dto.request.UpdateExpenseTransactionRequest;
import pl.investassist.expense.dto.response.ExpenseAnalyticsResponse;
import pl.investassist.expense.dto.response.ExpenseTransactionResponse;
import pl.investassist.expense.entity.ExpenseTransaction;
import pl.investassist.expense.enums.ClassificationSource;
import pl.investassist.expense.enums.ExpenseCategory;
import pl.investassist.expense.enums.FlowKind;

class ExpenseTransactionServiceTest extends ExpenseServiceTestSupport {

  @Test
  void updateTransaction_restrictsApplyToMatchingBySignAndSavesPhraseRuleForGateways() {
    UUID outflowId = UUID.randomUUID();
    ExpenseTransaction zalandoOutflow = entityTx(
        outflowId, userId, LocalDate.of(2026, 10, 2), "zalando", "Zalando", null,
        "-450.00", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);
    ExpenseTransaction otherOutflow = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 4), "zalando", "Zalando", null,
        "-120.00", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);
    ExpenseTransaction zalandoRefund = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 6), "zalando", "Zalando Zwrot", null,
        "450.00", FlowKind.REFUND, ExpenseCategory.REFUND);

    ExpenseTransaction chosenByHand = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 7), "zalando", "Zalando", null,
        "-60.00", FlowKind.EXPENSE, ExpenseCategory.GIFTS);
    chosenByHand.setClassificationSource(ClassificationSource.USER_OVERRIDE);

    when(transactionRepository.findByIdAndUserId(outflowId, userId)).thenReturn(Optional.of(zalandoOutflow));
    when(transactionRepository.save(any(ExpenseTransaction.class))).thenAnswer(inv -> inv.getArgument(0));
    when(transactionRepository.findAllByUserIdAndMerchantKey(userId, "zalando"))
        .thenReturn(List.of(zalandoOutflow, otherOutflow, zalandoRefund, chosenByHand));

    ExpenseTransactionResponse updated = transactionService.updateTransaction(
        userId,
        outflowId,
        new UpdateExpenseTransactionRequest(ExpenseCategory.SHOPPING, FlowKind.EXPENSE, false, "Clothes", true, true));

    assertThat(updated.category()).isEqualTo(ExpenseCategory.SHOPPING);
    assertThat(otherOutflow.getCategory()).isEqualTo(ExpenseCategory.SHOPPING);
    assertThat(otherOutflow.getFlowKind()).isEqualTo(FlowKind.EXPENSE);
    assertThat(otherOutflow.getClassificationSource()).isEqualTo(ClassificationSource.USER_RULE);

    assertThat(zalandoRefund.getCategory()).isEqualTo(ExpenseCategory.REFUND);
    assertThat(zalandoRefund.getFlowKind()).isEqualTo(FlowKind.REFUND);
    assertThat(chosenByHand.getCategory()).isEqualTo(ExpenseCategory.GIFTS);

    UUID gatewayTxId = UUID.randomUUID();
    ExpenseTransaction gatewayTx = entityTx(
        gatewayTxId, userId, LocalDate.of(2026, 10, 9), "payu", "Kurs", "kurs angielskiego",
        "-200.00", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);
    when(transactionRepository.findByIdAndUserId(gatewayTxId, userId)).thenReturn(Optional.of(gatewayTx));

    transactionService.updateTransaction(
        userId,
        gatewayTxId,
        new UpdateExpenseTransactionRequest(ExpenseCategory.EDUCATION, FlowKind.EXPENSE, false, null, true, false));

    verify(ruleRepository).upsertRule(
        any(UUID.class),
        eq(userId),
        eq("MERCHANT"),
        eq("zalando"),
        eq("Zalando"),
        eq("SHOPPING"),
        eq("EXPENSE"),
        eq("USER_OVERRIDE"));
    verify(ruleRepository).upsertRule(
        any(UUID.class),
        eq(userId),
        eq("PHRASE"),
        eq("kurs angielskiego"),
        eq("Kurs"),
        eq("EDUCATION"),
        eq("EXPENSE"),
        eq("USER_OVERRIDE"));
    verify(ruleRepository, never()).save(any());
  }

  @Test
  void ownershipIsolation_throwsResourceNotFoundForOtherUsersEntities() {
    UUID intruderId = UUID.randomUUID();
    UUID foreignId = UUID.randomUUID();

    when(statementRepository.findByIdAndUserId(foreignId, intruderId)).thenReturn(Optional.empty());
    when(transactionRepository.findByIdAndUserId(foreignId, intruderId)).thenReturn(Optional.empty());
    when(ruleRepository.findByIdAndUserId(foreignId, intruderId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> importService.deleteStatement(intruderId, foreignId))
        .isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> transactionService.updateTransaction(
        intruderId,
        foreignId,
        new UpdateExpenseTransactionRequest(ExpenseCategory.GROCERIES, FlowKind.EXPENSE, false, null, false, false)))
        .isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> transactionService.deleteRule(intruderId, foreignId))
        .isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> analyticsService.getAnalytics(intruderId, null, null, foreignId, null, false, "en"))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void updateTransaction_usesPhraseKeyForGatewayApplyToMatchingAndHandlesUserNotePreservationAndClearing() {
    UUID gatewayTxId = UUID.randomUUID();
    ExpenseTransaction gatewayTx = entityTx(
        gatewayTxId, userId, LocalDate.of(2026, 10, 9), "payu", "Kurs", "kurs angielskiego",
        "-200.00", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);
    gatewayTx.setUserNote("Saved note");

    ExpenseTransaction samePhrasePayu = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 12), "payu", "Kurs", "kurs angielskiego",
        "-250.00", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);
    ExpenseTransaction unrelatedPayu = entityTx(
        UUID.randomUUID(), userId, LocalDate.of(2026, 10, 13), "payu", "Sklep", "zakupy ubran",
        "-300.00", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);

    when(transactionRepository.findByIdAndUserId(gatewayTxId, userId)).thenReturn(Optional.of(gatewayTx));
    when(transactionRepository.save(any(ExpenseTransaction.class))).thenAnswer(inv -> inv.getArgument(0));
    when(transactionRepository.findAllByUserIdAndPhraseKey(userId, "kurs angielskiego"))
        .thenReturn(List.of(gatewayTx, samePhrasePayu));

    ExpenseTransactionResponse preservedNoteResp = transactionService.updateTransaction(
        userId,
        gatewayTxId,
        new UpdateExpenseTransactionRequest(ExpenseCategory.EDUCATION, FlowKind.EXPENSE, false, null, true, true));

    assertThat(preservedNoteResp.userNote()).isEqualTo("Saved note");
    assertThat(samePhrasePayu.getCategory()).isEqualTo(ExpenseCategory.EDUCATION);
    assertThat(samePhrasePayu.getClassificationSource()).isEqualTo(ClassificationSource.USER_RULE);
    assertThat(unrelatedPayu.getCategory()).isEqualTo(ExpenseCategory.OTHER_EXPENSE);

    verify(ruleRepository).upsertRule(
        any(UUID.class),
        eq(userId),
        eq("PHRASE"),
        eq("kurs angielskiego"),
        eq("Kurs"),
        eq("EDUCATION"),
        eq("EXPENSE"),
        eq("USER_OVERRIDE"));
    verify(transactionRepository).findAllByUserIdAndPhraseKey(userId, "kurs angielskiego");
    verify(transactionRepository, never()).findAllByUserIdAndMerchantKey(eq(userId), any());

    ExpenseTransactionResponse clearedNoteResp = transactionService.updateTransaction(
        userId,
        gatewayTxId,
        new UpdateExpenseTransactionRequest(ExpenseCategory.EDUCATION, FlowKind.EXPENSE, false, "", false, false));

    assertThat(clearedNoteResp.userNote()).isNull();
    assertThat(gatewayTx.getUserNote()).isNull();
  }

  @Test
  void updateTransaction_resolvesPositiveConsumptionCategoryAsRefundAndRejectsSignIncompatibleFlows() {
    UUID refundId = UUID.randomUUID();
    ExpenseTransaction refundTx = entityTx(
        refundId, userId, LocalDate.of(2026, 10, 6), "payu", "Payu Zwrot Sklep", "zwrot sklep",
        "450.00", FlowKind.REFUND, ExpenseCategory.REFUND);
    UUID outflowId = UUID.randomUUID();
    ExpenseTransaction outflowTx = entityTx(
        outflowId, userId, LocalDate.of(2026, 10, 2), "zalando", "Zalando", null,
        "-450.00", FlowKind.EXPENSE, ExpenseCategory.SHOPPING);

    when(transactionRepository.findByIdAndUserId(refundId, userId)).thenReturn(Optional.of(refundTx));
    when(transactionRepository.findByIdAndUserId(outflowId, userId)).thenReturn(Optional.of(outflowTx));
    when(transactionRepository.save(any(ExpenseTransaction.class))).thenAnswer(inv -> inv.getArgument(0));

    ExpenseTransactionResponse updatedRefund = transactionService.updateTransaction(
        userId,
        refundId,
        new UpdateExpenseTransactionRequest(ExpenseCategory.SHOPPING, null, false, null, false, false));

    assertThat(updatedRefund.category()).isEqualTo(ExpenseCategory.SHOPPING);
    assertThat(updatedRefund.flowKind()).isEqualTo(FlowKind.REFUND);
    assertThat(refundTx.getFlowKind()).isEqualTo(FlowKind.REFUND);

    stubUserPln();
    when(transactionRepository.findAllByUserIdOrderByTxDateDescCreatedAtDesc(userId))
        .thenReturn(List.of(refundTx, outflowTx));

    ExpenseAnalyticsResponse analytics = analyticsService.getAnalytics(
        userId, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31), null, null, false, "en");
    assertThat(analytics.kpis().totalExpenses()).isEqualByComparingTo("0.00");
    assertThat(analytics.kpis().totalRefundsNetted()).isEqualByComparingTo("450.00");

    assertThatThrownBy(() -> transactionService.updateTransaction(
        userId,
        refundId,
        new UpdateExpenseTransactionRequest(ExpenseCategory.SHOPPING, FlowKind.EXPENSE, false, null, false, false)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("error.bad_request");

    assertThatThrownBy(() -> transactionService.updateTransaction(
        userId,
        outflowId,
        new UpdateExpenseTransactionRequest(ExpenseCategory.INCOME, FlowKind.INCOME, false, null, false, false)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("error.bad_request");

    assertThatThrownBy(() -> transactionService.updateTransaction(
        userId,
        outflowId,
        new UpdateExpenseTransactionRequest(ExpenseCategory.REFUND, FlowKind.REFUND, false, null, false, false)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("error.bad_request");
  }

  @Test
  void updateTransaction_persistsMerchantRuleForGoogleKey() {
    UUID txId = UUID.randomUUID();
    ExpenseTransaction googleTx = entityTx(
        txId, userId, LocalDate.of(2026, 10, 15), "google", "Google", "google",
        "-37.99", FlowKind.EXPENSE, ExpenseCategory.OTHER_EXPENSE);

    when(transactionRepository.findByIdAndUserId(txId, userId)).thenReturn(Optional.of(googleTx));
    when(transactionRepository.save(any(ExpenseTransaction.class))).thenAnswer(inv -> inv.getArgument(0));

    transactionService.updateTransaction(
        userId,
        txId,
        new UpdateExpenseTransactionRequest(ExpenseCategory.SUBSCRIPTIONS, FlowKind.EXPENSE, false, null, true, false));

    verify(ruleRepository).upsertRule(
        any(UUID.class),
        eq(userId),
        eq("MERCHANT"),
        eq("google"),
        eq("Google"),
        eq("SUBSCRIPTIONS"),
        eq("EXPENSE"),
        eq("USER_OVERRIDE"));
  }
}
