import { Obligation } from '../models/Obligation.js';
import { PaymentBack } from '../models/PaymentBack.js';
import { LoanTransaction } from '../models/LoanTransaction.js';
import type { EntityDoc } from '../models/Entity.js';
import { normalizeCurrency } from '../lib/currency.js';

export interface EntityActivityItem {
  _id: string;
  date: Date;
  type: 'add' | 'pay';
  /** Which side of the relationship this affects */
  side: 'i_owe' | 'they_owe_me';
  amount: number;
  currency: string;
  label: string;
  memo?: string;
}

export async function getEntityActivity(
  userId: string,
  entity: EntityDoc
): Promise<EntityActivityItem[]> {
  const items: EntityActivityItem[] = [];
  const entityDefault = entity.currency ?? 'PKR';

  const obligations = await Obligation.find({ userId, entityId: entity._id })
    .populate('sourceTransactionId', 'date memo currency')
    .populate('automationId', 'name percentage');

  for (const o of obligations) {
    const src = o.sourceTransactionId as {
      date?: Date;
      memo?: string;
      currency?: string;
    } | null;
    const auto = o.automationId as { name?: string; percentage?: number } | null;
    const currency = normalizeCurrency(
      o.currency ?? src?.currency,
      entityDefault
    );
    const label = auto?.name
      ? `${auto.name} (${auto.percentage}%)`
      : src
        ? 'From income'
        : 'Loan taken';

    items.push({
      _id: o._id.toString(),
      date: src?.date ?? o.createdAt,
      type: 'add',
      side: 'i_owe',
      amount: o.totalDue,
      currency,
      label,
      memo: o.memo ?? src?.memo,
    });
  }

  const paymentBacks = await PaymentBack.find({
    userId,
    entityId: entity._id,
  }).populate('transactionId', 'date memo currency');

  for (const pb of paymentBacks) {
    const txn = pb.transactionId as {
      date?: Date;
      memo?: string;
      currency?: string;
    } | null;
    items.push({
      _id: pb._id.toString(),
      date: pb.date ?? txn?.date ?? pb.createdAt,
      type: 'pay',
      side: 'i_owe',
      amount: pb.totalAmount,
      currency: normalizeCurrency(pb.currency ?? txn?.currency, entityDefault),
      label: 'Paid back',
      memo: txn?.memo,
    });
  }

  const loanTxns = await LoanTransaction.find({
    userId,
    entityId: entity._id,
  }).sort({ date: -1 });

  for (const lt of loanTxns) {
    const isAdd = lt.type === 'loan_given' || lt.type === 'loan_received';
    const side: 'i_owe' | 'they_owe_me' =
      lt.type === 'loan_given' || lt.type === 'repayment_received'
        ? 'they_owe_me'
        : 'i_owe';
    items.push({
      _id: lt._id.toString(),
      date: lt.date,
      type: isAdd ? 'add' : 'pay',
      side,
      amount: lt.amount,
      currency: normalizeCurrency(lt.currency, entityDefault),
      label:
        lt.type === 'loan_given'
          ? 'Loan given'
          : lt.type === 'repayment_received'
            ? 'Repayment received'
            : lt.type === 'loan_received'
              ? 'Loan taken'
              : 'Paid back',
      memo: lt.memo ?? undefined,
    });
  }

  return items.sort((a, b) => new Date(b.date).getTime() - new Date(a.date).getTime());
}
