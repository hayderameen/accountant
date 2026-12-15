import { useMemo, useState } from "react";
import { useNavigate } from "react-router-dom";
import { api, type Transaction } from "../api/client";
import { useCachedQuery } from "../hooks/useDataSync";
import { TransactionItem } from "./TransactionItem";
import { SkeletonLedger } from "./Skeleton";
import { SummaryBoxPair } from "./LedgerSummary";
import { PeriodSelector } from "./PeriodSelector";
import { getRange, type RangeMode } from "../lib/dateRange";
import {
  groupByMonthAndDay,
  startOfMonth,
  toApiDate,
} from "../lib/groupTransactions";
import { totalsByCurrency } from "../lib/currencyTotals";

export type FilteredLedgerData = {
  title: string;
  eyebrow?: string;
  transactions: Transaction[];
};

interface FilteredLedgerViewProps {
  /** Unique per filter, e.g. `category:<id>`; null while params are missing */
  cacheKey: string | null;
  /** Loads the header info and the transactions for the given ISO range */
  load: (from: string, to: string) => Promise<FilteredLedgerData>;
  backTo: string;
  backLabel: string;
  emptyText: string;
}

/** Ledger-style list (period selector, month summaries, day groups) for one filter. */
export function FilteredLedgerView({
  cacheKey,
  load,
  backTo,
  backLabel,
  emptyText,
}: FilteredLedgerViewProps) {
  const navigate = useNavigate();
  const [rangeMode, setRangeMode] = useState<RangeMode>("month");
  const [viewMonth, setViewMonth] = useState(() => startOfMonth(new Date()));
  const [customFrom, setCustomFrom] = useState("");
  const [customTo, setCustomTo] = useState("");
  const [deleteError, setDeleteError] = useState("");

  const { from, to } = useMemo(
    () => getRange(rangeMode, viewMonth, customFrom, customTo),
    [rangeMode, viewMonth, customFrom, customTo],
  );
  const fromStr = toApiDate(from);
  const toStr = toApiDate(to);

  const { data, loading, setData } = useCachedQuery<FilteredLedgerData>(
    cacheKey ? `ledger:${cacheKey}:${fromStr}:${toStr}` : null,
    () => load(fromStr, toStr),
    [cacheKey, fromStr, toStr],
  );

  const transactions = useMemo(() => data?.transactions ?? [], [data]);
  const months = useMemo(() => groupByMonthAndDay(transactions), [transactions]);
  const combinedSummary = useMemo(
    () => totalsByCurrency(transactions),
    [transactions],
  );

  const combinedTitle = useMemo(() => {
    if (rangeMode === "3m") return "Last 3 months";
    if (rangeMode === "6m") return "Last 6 months";
    if (rangeMode === "year") return "Last 12 months";
    if (rangeMode === "custom") {
      const opts = { month: "short", year: "numeric" } as const;
      return `${from.toLocaleDateString(undefined, opts)} – ${to.toLocaleDateString(undefined, opts)}`;
    }
    return "Combined";
  }, [rangeMode, from, to]);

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

  const handleUpdated = (updated: Transaction) =>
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

  return (
    <div className="fade-up">
      <button
        type="button"
        onClick={() => navigate(backTo)}
        className="btn-ghost mb-4"
      >
        ← {backLabel}
      </button>

      <div className="mb-4">
        {data?.eyebrow && <p className="section-label mb-1">{data.eyebrow}</p>}
        <h1 className="page-title">{data?.title ?? "\u00a0"}</h1>
      </div>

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
      ) : months.length === 0 ? (
        <p className="muted text-sm">{emptyText}</p>
      ) : (
        <div className="space-y-6">
          {rangeMode !== "month" && combinedSummary.length > 0 && (
            <SummaryBoxPair
              label={combinedTitle}
              byCurrency={combinedSummary}
              loanByCurrency={[]}
              accent
            />
          )}

          {months.map((month) => (
            <section key={month.key}>
              <SummaryBoxPair
                label={month.label}
                byCurrency={month.byCurrency}
                loanByCurrency={[]}
              />
              <div className="space-y-4">
                {month.days.map((day) => (
                  <div key={day.key}>
                    <p className="section-label mb-2">{day.label}</p>
                    <div className="space-y-2">
                      {day.transactions.map((t) => (
                        <TransactionItem
                          key={t._id}
                          transaction={t}
                          hideDate
                          onDelete={handleDelete}
                          onUpdated={handleUpdated}
                        />
                      ))}
                    </div>
                  </div>
                ))}
              </div>
            </section>
          ))}
        </div>
      )}
    </div>
  );
}
