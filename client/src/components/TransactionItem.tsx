import { useState } from "react";
import { api, formatMoney, type Transaction, type Category } from "../api/client";
import { EditEntrySheet } from "./EditEntrySheet";
import { FALLBACK_CURRENCY } from "../lib/currencies";
import { transactionCurrency } from "../lib/currencyTotals";

function categoryName(categoryId?: Category | string): string | undefined {
  if (categoryId && typeof categoryId === "object") return categoryId.name;
  return undefined;
}

export function transactionTitle(t: Transaction): string {
  if (t.memo?.trim()) return t.memo.trim();
  const cat = categoryName(t.categoryId);
  if (cat) return cat;
  // Friendlier labels for loan-linked transactions
  if (t.entityId) {
    if (t.type === "expense") return "Loan repayment";
    if (t.type === "income")  return "Loan received";
  }
  return t.type.charAt(0).toUpperCase() + t.type.slice(1);
}

export function transactionSubtitle(
  t: Transaction,
  opts?: { hideDate?: boolean },
): string {
  const parts: string[] = [];
  const d = new Date(t.date);
  if (!opts?.hideDate) {
    parts.push(d.toLocaleDateString());
  }
  parts.push(d.toLocaleTimeString("en-US", { hour: "numeric", minute: "2-digit", hour12: true }));
  const cat = categoryName(t.categoryId);
  if (cat) parts.push(cat);
  if (typeof t.accountId === "object" && t.accountId?.name)
    parts.push(t.accountId.name);
  return parts.join(" · ");
}

export function isLoanTransaction(t: Transaction): boolean {
  return Boolean(t.entityId);
}

/** Amount and date can only change on plain expenses not linked to a loan. */
export function canEditAmountAndDate(t: Transaction): boolean {
  return t.type === "expense" && !t.entityId;
}

const amountClass = {
  income:   "amount-in",
  expense:  "amount-out",
  transfer: "amount-transfer",
} as const;

export function signedAmount(t: Transaction, fallbackCurrency = FALLBACK_CURRENCY): string {
  const currency = transactionCurrency(t, fallbackCurrency);
  const value = formatMoney(t.amount, currency);
  if (t.type === "income") return `+${value}`;
  if (t.type === "expense") return `-${value}`;
  return value;
}

interface TransactionItemProps {
  transaction: Transaction;
  fallbackCurrency?: string;
  hideDate?: boolean;
  onDelete?: (id: string) => void;
  /** When provided, tapping the row opens an editor; receives the updated transaction */
  onUpdated?: (t: Transaction) => void;
}

export function TransactionItem({
  transaction: t,
  fallbackCurrency = FALLBACK_CURRENCY,
  hideDate,
  onDelete,
  onUpdated,
}: TransactionItemProps) {
  const [editing, setEditing] = useState(false);
  const editable = Boolean(onUpdated);
  const fullEdit = canEditAmountAndDate(t);
  const subtitle  = transactionSubtitle(t, { hideDate });
  const isLoan    = isLoanTransaction(t);
  const transactionDate = new Date(t.date);
  const dayShort = transactionDate.toLocaleDateString("en-US", { weekday: "short" });
  const dayFull = transactionDate.toLocaleDateString("en-US", { weekday: "long" });

  return (
    <div
      className="list-row items-center"
      style={isLoan ? {
        borderColor: "rgba(100,210,255,0.18)",
        background:  "rgba(100,210,255,0.045)",
      } : undefined}
    >
      <div
        className="min-w-0 flex-1"
        role={editable ? "button" : undefined}
        tabIndex={editable ? 0 : undefined}
        aria-label={editable ? `Edit ${transactionTitle(t)}` : undefined}
        style={editable ? { cursor: "pointer" } : undefined}
        onClick={editable ? () => setEditing(true) : undefined}
        onKeyDown={
          editable
            ? (e) => {
                if (e.key === "Enter" || e.key === " ") {
                  e.preventDefault();
                  setEditing(true);
                }
              }
            : undefined
        }
      >
        <div className="flex min-w-0 items-center gap-1.5">
          <p
            className="truncate"
            style={{ fontWeight: 500, color: "var(--color-paper)" }}
          >
            {transactionTitle(t)}
          </p>
          <span
            title={dayFull}
            style={{
              flexShrink: 0,
              fontSize: "0.58rem",
              fontWeight: 650,
              letterSpacing: "0.07em",
              textTransform: "uppercase",
              color: "var(--color-paper-muted)",
              background: "rgba(255,255,255,0.07)",
              border: "1px solid rgba(255,255,255,0.1)",
              borderRadius: 5,
              padding: "1px 5px",
            }}
          >
            {dayShort}
          </span>
          {isLoan && (
            <span
              style={{
                flexShrink: 0,
                fontSize: "0.62rem",
                fontWeight: 600,
                letterSpacing: "0.06em",
                textTransform: "uppercase",
                color: "var(--color-blue)",
                background: "rgba(100,210,255,0.12)",
                border: "1px solid rgba(100,210,255,0.22)",
                borderRadius: 4,
                padding: "1px 5px",
              }}
            >
              loan
            </span>
          )}
        </div>
        {subtitle && (
          <p
            className="mt-0.5 truncate"
            style={{ fontSize: "0.78rem", color: "var(--color-mist)" }}
          >
            {subtitle}
          </p>
        )}
      </div>
      <div className="flex shrink-0 items-center gap-2">
        <p
          className={`tabular-nums ${amountClass[t.type]}`}
          style={{ fontSize: "0.93rem", fontWeight: 600 }}
        >
          {signedAmount(t, fallbackCurrency)}
        </p>
        {onDelete && (
          <button
            type="button"
            onClick={() => onDelete(t._id)}
            aria-label="Delete transaction"
            style={{
              padding: "2px 6px",
              borderRadius: 5,
              fontSize: "0.72rem",
              color: "var(--color-mist)",
              transition: "color 140ms ease, background 140ms ease",
            }}
            onMouseEnter={(e) => {
              (e.currentTarget as HTMLButtonElement).style.color = "var(--color-red)";
              (e.currentTarget as HTMLButtonElement).style.background = "rgba(248,113,113,0.1)";
            }}
            onMouseLeave={(e) => {
              (e.currentTarget as HTMLButtonElement).style.color = "var(--color-mist)";
              (e.currentTarget as HTMLButtonElement).style.background = "transparent";
            }}
          >
            ✕
          </button>
        )}
      </div>
      {editing && onUpdated && (
        <EditEntrySheet
          title={`Edit ${t.type}`}
          subtitle={`${signedAmount(t, fallbackCurrency)} · ${transactionDate.toLocaleDateString()}`}
          memo={t.memo ?? ""}
          editAmountAndDate={fullEdit}
          amount={t.amount}
          currency={transactionCurrency(t, fallbackCurrency)}
          date={t.date}
          lockedNote={
            t.entityId
              ? "Amount and date are locked because this is linked to a loan."
              : "Only expenses can have their amount and date edited."
          }
          onClose={() => setEditing(false)}
          onSave={async (values) => {
            const updated = await api.updateTransaction(t._id, values);
            onUpdated({
              ...t,
              memo: updated.memo,
              amount: updated.amount,
              date: updated.date,
            });
          }}
        />
      )}
    </div>
  );
}
