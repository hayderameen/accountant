import { LoanTransaction } from '../models/LoanTransaction.js';
import { normalizeCurrency } from '../lib/currency.js';
import { getEntityObligationSummariesByCurrency } from './paymentBackService.js';

export interface CurrencyBalance {
  currency: string;
  balance: number;
}

export interface NetCurrencyBalance {
  currency: string;
  /** Signed: positive = they owe you, negative = you owe them */
  balance: number;
  theyOweMe: number;
  iOwe: number;
}

/** They-owe-me side of LoanTransaction ledger only. */
function theyOweMeDelta(type: string, amount: number): number {
  if (type === 'loan_given') return amount;
  if (type === 'repayment_received') return -amount;
  return 0;
}

export async function getLoanBalancesByCurrency(
  userId: string,
  entityId: string,
  entityDefaultCurrency = 'PKR'
): Promise<CurrencyBalance[]> {
  const txns = await LoanTransaction.find({ userId, entityId });
  const map = new Map<string, number>();

  for (const t of txns) {
    const currency = normalizeCurrency(t.currency, entityDefaultCurrency);
    const delta = theyOweMeDelta(t.type, t.amount);
    if (delta === 0) continue;
    map.set(currency, (map.get(currency) ?? 0) + delta);
  }

  return [...map.entries()]
    .map(([currency, balance]) => ({ currency, balance }))
    .filter((row) => row.balance !== 0)
    .sort((a, b) => a.currency.localeCompare(b.currency));
}

export async function getLoanBalanceForCurrency(
  userId: string,
  entityId: string,
  currency: string,
  entityDefaultCurrency = 'PKR'
): Promise<number> {
  const target = normalizeCurrency(currency, entityDefaultCurrency);
  const rows = await getLoanBalancesByCurrency(userId, entityId, entityDefaultCurrency);
  return rows.find((row) => row.currency === target)?.balance ?? 0;
}

/**
 * Net per currency across both ledgers:
 * theyOweMe (loan_given − repayment_received) − iOwe (open obligations).
 * Positive = they owe you; negative = you owe them.
 */
export async function getEntityNetBalancesByCurrency(
  userId: string,
  entityId: string,
  entityDefaultCurrency = 'PKR'
): Promise<NetCurrencyBalance[]> {
  const [loanRows, obligationRows] = await Promise.all([
    getLoanBalancesByCurrency(userId, entityId, entityDefaultCurrency),
    getEntityObligationSummariesByCurrency(userId, entityId, entityDefaultCurrency),
  ]);

  const map = new Map<string, { theyOweMe: number; iOwe: number }>();

  for (const row of loanRows) {
    const current = map.get(row.currency) ?? { theyOweMe: 0, iOwe: 0 };
    current.theyOweMe += row.balance;
    map.set(row.currency, current);
  }

  for (const row of obligationRows) {
    const current = map.get(row.currency) ?? { theyOweMe: 0, iOwe: 0 };
    current.iOwe += row.remaining;
    map.set(row.currency, current);
  }

  return [...map.entries()]
    .map(([currency, { theyOweMe, iOwe }]) => ({
      currency,
      theyOweMe,
      iOwe,
      balance: theyOweMe - iOwe,
    }))
    .filter((row) => row.balance !== 0 || row.theyOweMe !== 0 || row.iOwe !== 0)
    .sort((a, b) => a.currency.localeCompare(b.currency));
}

export function assertRepaymentWithinBalance(
  amount: number,
  balance: number,
  currency: string
): void {
  if (amount > balance) {
    throw new Error(
      `Repayment cannot exceed ${(balance / 100).toFixed(2)} ${currency} owed`
    );
  }
}

/** @deprecated use getLoanBalancesByCurrency */
export async function getLoanBalance(userId: string, entityId: string): Promise<number> {
  const rows = await getLoanBalancesByCurrency(userId, entityId);
  return rows.reduce((sum, row) => sum + row.balance, 0);
}
