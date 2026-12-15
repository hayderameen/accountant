import type { ReactNode } from "react";
import { formatMoney } from "../api/client";
import type { CurrencyTotals, LoanCurrencyTotals } from "../lib/currencyTotals";

/* ── Ledger summary boxes ──────────────────────────────────────────────────────── */

function IncomeExpenseRow({ currency, income, expense }: CurrencyTotals) {
  const net = income - expense;
  return (
    <div
      className="flex flex-wrap gap-x-4 gap-y-0.5"
      style={{ fontSize: "0.84rem" }}
    >
      <span className="section-label w-full" style={{ marginBottom: 2 }}>
        {currency}
      </span>
      {income > 0 && (
        <span className="amount-in tabular-nums">
          +{formatMoney(income, currency)}
        </span>
      )}
      {expense > 0 && (
        <span className="amount-out tabular-nums">
          −{formatMoney(expense, currency)}
        </span>
      )}
      <span
        className="tabular-nums"
        style={{
          color: net >= 0 ? "var(--color-green)" : "var(--color-red)",
          opacity: 0.7,
          fontSize: "0.79rem",
        }}
      >
        Net {net >= 0 ? "+" : "−"}
        {formatMoney(Math.abs(net), currency)}
      </span>
    </div>
  );
}

function LoanRow({
  currency,
  borrowed,
  lent,
  borrowedRepaid,
  lentRepaid,
}: LoanCurrencyTotals) {
  const metrics = [
    {
      label: "Taken",
      amount: borrowed,
      color: "#ff9f0a",
      background: "rgba(255,159,10,0.09)",
    },
    {
      label: "Owed to me",
      amount: lent,
      color: "var(--color-blue)",
      background: "rgba(100,210,255,0.09)",
    },
    {
      label: "Paid back",
      amount: borrowedRepaid,
      color: "var(--color-red)",
      background: "rgba(255,69,58,0.08)",
    },
    {
      label: "Repaid to me",
      amount: lentRepaid,
      color: "var(--color-green)",
      background: "rgba(48,209,88,0.08)",
    },
  ].filter(({ amount }) => amount > 0);

  return (
    <div>
      <div className="mb-2 flex items-center gap-2">
        <span className="section-label">{currency}</span>
        <span
          className="h-px flex-1"
          style={{ background: "rgba(255,255,255,0.08)" }}
        />
      </div>
      <div className="grid grid-cols-1 gap-2">
        {metrics.map(({ label, amount, color, background }) => (
          <div
            key={label}
            style={{
              padding: "9px 10px",
              borderRadius: 10,
              background,
              border: `1px solid color-mix(in srgb, ${color} 22%, transparent)`,
            }}
          >
            <span
              className="block"
              style={{
                color,
                fontSize: "0.61rem",
                fontWeight: 650,
                letterSpacing: "0.07em",
                textTransform: "uppercase",
                marginBottom: 3,
              }}
            >
              {label}
            </span>
            <span
              className="block tabular-nums"
              style={{ color, fontSize: "0.88rem", fontWeight: 600 }}
            >
              {formatMoney(amount, currency)}
            </span>
          </div>
        ))}
      </div>
    </div>
  );
}

function SummaryBox({
  title,
  accent,
  children,
}: {
  title: string;
  accent?: boolean;
  children: ReactNode;
}) {
  return (
    <div
      className={accent ? "panel-accent" : "panel"}
      style={{ padding: "10px 13px", borderRadius: 13 }}
    >
      <p
        style={{
          fontSize: "0.68rem",
          fontWeight: 600,
          letterSpacing: "0.09em",
          textTransform: "uppercase",
          marginBottom: "0.55rem",
          color: accent ? "var(--color-sage-bright)" : "var(--color-mist)",
        }}
      >
        {title}
      </p>
      <div className="space-y-2.5">{children}</div>
    </div>
  );
}

export function SummaryBoxPair({
  label,
  byCurrency,
  loanByCurrency,
  accent,
}: {
  label: string;
  byCurrency: CurrencyTotals[];
  loanByCurrency: LoanCurrencyTotals[];
  accent?: boolean;
}) {
  const hasIncome = byCurrency.length > 0;
  const hasLoans = loanByCurrency.length > 0;
  if (!hasIncome && !hasLoans) return null;

  return (
    <div
      className="mb-3 grid gap-2"
      style={{ gridTemplateColumns: hasIncome && hasLoans ? "1fr 1fr" : "1fr" }}
    >
      {hasIncome && (
        <SummaryBox title={label} accent={accent}>
          {byCurrency.map((row) => (
            <IncomeExpenseRow key={row.currency} {...row} />
          ))}
        </SummaryBox>
      )}
      {hasLoans && (
        <SummaryBox title="Loans" accent={accent}>
          {loanByCurrency.map((row) => (
            <LoanRow key={row.currency} {...row} />
          ))}
        </SummaryBox>
      )}
    </div>
  );
}

