import type {
  CommitStatementRequest,
  ExpenseCategory,
  PreviewTransactionItem,
  StatementPreviewResponse,
} from '../types/expense.types.ts';
import {
  getSelectableCategoriesForAmount,
  isFlowCompatibleWithAmount,
  resolveCategoryFlowKind,
} from './expenseFormatters.ts';

export interface RowOverride {
  category: ExpenseCategory;
  excluded: boolean;
  rememberRule: boolean;
}

export function buildInitialOverrides(
  transactions: PreviewTransactionItem[]
): Record<string, RowOverride> {
  const overrides: Record<string, RowOverride> = {};
  for (const tx of transactions) {
    const selectable = getSelectableCategoriesForAmount(tx.amount);
    overrides[tx.id] = {
      category: selectable.includes(tx.category) ? tx.category : (selectable[0] ?? 'OTHER_EXPENSE'),
      excluded: false,
      rememberRule: false,
    };
  }
  return overrides;
}

export function buildCommitStatementPayload(
  preview: StatementPreviewResponse,
  overrides: Record<string, RowOverride>,
  accountLabel: string
): CommitStatementRequest {
  return {
    fileName: preview.fileName,
    fileHashSha256: preview.fileHashSha256,
    format: preview.format,
    bankProfile: preview.detectedBankProfile,
    accountLabel: accountLabel.trim() || null,
    currency: preview.currency,
    periodStart: preview.periodStart,
    periodEnd: preview.periodEnd,
    openingBalance: preview.reconciliation.openingBalance,
    closingBalance: preview.reconciliation.closingBalance,
    calculatedInflows: preview.reconciliation.calculatedInflows,
    calculatedOutflows: preview.reconciliation.calculatedOutflows,
    reconciliationStatus: preview.reconciliation.status,
    reconciliationDelta: preview.reconciliation.discrepancy,
    transactions: preview.transactions.map((tx) => {
      const ov = overrides[tx.id];
      const finalCategory = ov ? ov.category : tx.category;
      const changedCategory = finalCategory !== tx.category;
      const finalFlow =
        !changedCategory && isFlowCompatibleWithAmount(tx.flowKind, tx.amount)
          ? tx.flowKind
          : resolveCategoryFlowKind(finalCategory, tx.amount);
      return {
        txDate: tx.txDate,
        bookingDate: tx.bookingDate,
        rawDescription: tx.rawDescription,
        merchantKey: tx.merchantKey,
        merchantDisplay: tx.merchantDisplay,
        phraseKey: tx.phraseKey,
        amount: tx.amount,
        currency: tx.currency,
        baseAmount: tx.baseAmount,
        baseCurrency: tx.baseCurrency,
        fxRate: tx.fxRate,
        fxDegraded: tx.fxDegraded,
        flowKind: finalFlow,
        category: finalCategory,
        classificationSource: changedCategory ? 'USER_OVERRIDE' : tx.classificationSource,
        confidence: changedCategory ? 1 : tx.confidence,
        fingerprint: tx.fingerprint,
        excluded: ov ? ov.excluded : false,
        rememberRule: ov ? ov.rememberRule : false,
      };
    }),
  };
}
