import { useMemo, useState, type FormEvent } from "react";
import { useNavigate } from "react-router-dom";
import {
  api,
  type LoanTransaction,
  type Obligation,
  type Transaction,
} from "../api/client";
import { useCachedQuery } from "../hooks/useDataSync";
import { TransactionItem } from "../components/TransactionItem";
import { LoanTransactionItem } from "../components/LoanTransactionItem";
import { SkeletonLedger } from "../components/Skeleton";
import { SummaryBoxPair } from "../components/LedgerSummary";
import { PeriodSelector } from "../components/PeriodSelector";
import { getRange, type RangeMode } from "../lib/dateRange";
import {
  formatMonthLabel,
  groupByMonthAndDay,
  groupLoansByMonth,
  groupObligationsByMonth,
  mergeDayItems,
  mergeLoanTotals,
  monthKey,
  startOfMonth,
  toApiDate,
  type MonthGroup,
} from "../lib/groupTransactions";
import {
  entityTransactionLoanTotals,
  loanTotalsByCurrency,
  obligationLoanTotals,
  totalsByCurrency,
  type LoanCurrencyTotals,
} from "../lib/currencyTotals";

function SearchIcon() {
  return (
    <svg width="17" height="17" viewBox="0 0 24 24" fill="none" aria-hidden>
      <circle cx="11" cy="11" r="6.5" stroke="currentColor" strokeWidth="1.8" />
      <path d="m16 16 4 4" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
    </svg>
  );
}

/* ── Main page ───────────────────────────────────────────────────────────── */

type LedgerData = {
  transactions: Transaction[];
  loans: LoanTransaction[];
  obligations: Obligation[];
};

export function TransactionsPage() {
  const navigate = useNavigate();
  const [rangeMode, setRangeMode] = useState<RangeMode>("month");
  const [viewMonth, setViewMonth] = useState(() => startOfMonth(new Date()));
  const [customFrom, setCustomFrom] = useState("");
  const [customTo, setCustomTo] = useState("");
  const [deleteError, setDeleteError] = useState("");
  const [searchQuery, setSearchQuery] = useState("");

  const { from, to } = useMemo(
    () => getRange(rangeMode, viewMonth, customFrom, customTo),
    [rangeMode, viewMonth, customFrom, customTo],
  );
  const fromStr = toApiDate(from);
  const toStr = toApiDate(to);

  const { data, loading, setData } = useCachedQuery<LedgerData>(
    `ledger:${fromStr}:${toStr}`,
    async () => {
      const [transactions, loans, obligations] = await Promise.all([
        api.getTransactions({ from: fromStr, to: toStr }),
        api.getLoanTransactions({ from: fromStr, to: toStr }),
        api.getAllObligations({ from: fromStr, to: toStr }),
      ]);
      return { transactions, loans, obligations };
    },
    [fromStr, toStr],
  );

  const transactions = data?.transactions ?? [];
  const loans = data?.loans ?? [];
  const obligations = data?.obligations ?? [];

  const handleDelete = async (id: string) => {
    if (!confirm("Delete this transaction?")) return;
    setDeleteError("");
    try {
      await api.deleteTransaction(id);
      setData((prev) =>
        prev
          ? {
              ...prev,
              transactions: prev.transactions.filter((t) => t._id !== id),
            }
          : prev,
      );
    } catch (err) {
      setDeleteError(err instanceof Error ? err.message : "Delete failed");
    }
  };

  const updateTransaction = (updated: Transaction) =>
    setData((prev) =>
      prev
        ? {
            ...prev,
            transactions: prev.transactions.map((t) =>
              t._id === updated._id ? updated : t,
            ),
          }
        : prev,
    );

  const updateLoan = (updated: LoanTransaction) =>
    setData((prev) =>
      prev
        ? {
            ...prev,
            loans: prev.loans.map((l) => (l._id === updated._id ? updated : l)),
          }
        : prev,
    );

  const handleSearch = (event: FormEvent) => {
    event.preventDefault();
    const query = searchQuery.trim();
    if (!query) return;
    navigate(`/transactions/search?q=${encodeURIComponent(query)}`);
  };

  const months = useMemo(
    () => groupByMonthAndDay(transactions, loans),
    [transactions, loans],
  );

  // Per-month loan totals: merge all three sources
  // 1. LoanTransactions (they_owe_me direction: loan_given, repayment_received)
  // 2. Obligations (i_owe direction: loan taken = totalDue)
  // 3. Entity-linked expense Transactions (i_owe direction: repayment made, old records)
  const loansByMonthKey = useMemo(() => {
    const fromLoanTxns = groupLoansByMonth(loans);
    const fromObligations = groupObligationsByMonth(obligations);

    // Group entity-linked regular transactions by month
    const entityByMonth = new Map<string, Transaction[]>();
    for (const t of transactions) {
      if (!t.entityId) continue;
      const k = monthKey(new Date(t.date));
      if (!entityByMonth.has(k)) entityByMonth.set(k, []);
      entityByMonth.get(k)!.push(t);
    }

    const allKeys = new Set([
      ...fromLoanTxns.keys(),
      ...fromObligations.keys(),
      ...entityByMonth.keys(),
    ]);
    const result = new Map<string, LoanCurrencyTotals[]>();
    for (const k of allKeys) {
      const a = fromLoanTxns.get(k) ?? [];
      const b = fromObligations.get(k) ?? [];
      const c = entityByMonth.has(k)
        ? entityTransactionLoanTotals(entityByMonth.get(k)!)
        : [];
      result.set(k, mergeLoanTotals(mergeLoanTotals(a, b), c));
    }
    return result;
  }, [loans, obligations, transactions]);

  // Collect all month keys that appear in either regular transactions or loans
  const allMonthKeys = useMemo(() => {
    const txnKeys = new Set(months.map((m) => m.key));
    const loanKeys = new Set(loansByMonthKey.keys());
    const combined = new Set([...txnKeys, ...loanKeys]);
    return [...combined].sort((a, b) => b.localeCompare(a));
  }, [months, loansByMonthKey]);

  // Month lookup map for quick access
  const monthByKey = useMemo(
    () => new Map<string, MonthGroup>(months.map((m) => [m.key, m])),
    [months],
  );

  // Combined totals for multi-month header
  const combinedSummary = useMemo(
    () => totalsByCurrency(transactions),
    [transactions],
  );
  const combinedLoanSummary = useMemo(() => {
    const fromLoanTxns = loanTotalsByCurrency(loans);
    const fromObls = obligationLoanTotals(obligations);
    const fromEntityTxn = entityTransactionLoanTotals(transactions);
    return mergeLoanTotals(
      mergeLoanTotals(fromLoanTxns, fromObls),
      fromEntityTxn,
    );
  }, [loans, obligations, transactions]);

  const combinedTitle = useMemo(() => {
    if (rangeMode === "3m") return "Last 3 months";
    if (rangeMode === "6m") return "Last 6 months";
    if (rangeMode === "year") return "Last 12 months";
    if (rangeMode === "custom") {
      const fl = from.toLocaleDateString(undefined, {
        month: "short",
        year: "numeric",
      });
      const tl = to.toLocaleDateString(undefined, {
        month: "short",
        year: "numeric",
      });
      return `${fl} – ${tl}`;
    }
    return "Combined";
  }, [rangeMode, from, to]);

  const hasData = months.length > 0 || loans.length > 0;

  return (
    <div className="fade-up">
      <h1 className="page-title mb-4">Transactions</h1>

      <form onSubmit={handleSearch} className="mb-4 flex gap-2">
        <div className="relative flex-1">
          <span
            className="pointer-events-none absolute inset-y-0 left-3 flex items-center"
            style={{ color: "var(--color-mist)" }}
          >
            <SearchIcon />
          </span>
          <input
            type="search"
            value={searchQuery}
            onChange={(event) => setSearchQuery(event.target.value)}
            placeholder="Search transactions"
            className="field w-full"
            style={{ paddingLeft: 38 }}
          />
        </div>
        <button type="submit" className="btn-ghost shrink-0" disabled={!searchQuery.trim()}>
          Search
        </button>
      </form>

      <div className="mb-4">
        <PeriodSelector
          rangeMode={rangeMode}
          onRangeModeChange={setRangeMode}
          viewMonth={viewMonth}
          onViewMonthChange={setViewMonth}
          customFrom={customFrom}
          customTo={customTo}
          onCustomFromChange={setCustomFrom}
          onCustomToChange={setCustomTo}
        />
      </div>

      {deleteError && (
        <div
          className="mb-3 rounded-xl px-3 py-2 text-sm"
          style={{
            color: "var(--color-red)",
            background: "rgba(255,69,58,0.08)",
            border: "1px solid rgba(255,69,58,0.18)",
          }}
        >
          {deleteError}
        </div>
      )}

      {loading ? (
        <SkeletonLedger />
      ) : !hasData ? (
        <p className="muted text-sm">No transactions in this period.</p>
      ) : (
        <div className="space-y-6">
          {/* Combined summary header for multi-month ranges */}
          {rangeMode !== "month" &&
            (combinedSummary.length > 0 || combinedLoanSummary.length > 0) && (
              <SummaryBoxPair
                label={combinedTitle}
                byCurrency={combinedSummary}
                loanByCurrency={combinedLoanSummary}
                accent
              />
            )}

          {allMonthKeys.map((mKey) => {
            const month = monthByKey.get(mKey);
            const loanByCurrency = loansByMonthKey.get(mKey) ?? [];
            const byCurrency = month?.byCurrency ?? [];

            // Derive label for loan-only months
            const [year, mon] = mKey.split("-").map(Number);
            const monthLabel =
              month?.label ?? formatMonthLabel(new Date(year, mon - 1, 1));

            return (
              <section key={mKey}>
                <SummaryBoxPair
                  label={monthLabel}
                  byCurrency={byCurrency}
                  loanByCurrency={loanByCurrency}
                />

                {month && (
                  <div className="space-y-4">
                    {month.days.map((day) => {
                      const items = mergeDayItems(day.transactions, day.loans);
                      return (
                        <div key={day.key}>
                          <p className="section-label mb-2">{day.label}</p>
                          <div className="space-y-2">
                            {items.map((item) =>
                              item.kind === "transaction" ? (
                                <TransactionItem
                                  key={item.id}
                                  transaction={item.transaction}
                                  hideDate
                                  onDelete={handleDelete}
                                  onUpdated={updateTransaction}
                                />
                              ) : (
                                <LoanTransactionItem
                                  key={item.id}
                                  loan={item.loan}
                                  hideDate
                                  onUpdated={updateLoan}
                                />
                              ),
                            )}
                          </div>
                        </div>
                      );
                    })}
                  </div>
                )}
              </section>
            );
          })}
        </div>
      )}
    </div>
  );
}
