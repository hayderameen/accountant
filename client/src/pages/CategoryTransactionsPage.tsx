import { useMemo, useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import { api, type Category, type Transaction } from "../api/client";
import { useCachedQuery } from "../hooks/useDataSync";
import { TransactionItem } from "../components/TransactionItem";
import { SkeletonLedger } from "../components/Skeleton";
import { SummaryBoxPair } from "../components/LedgerSummary";
import { PeriodSelector } from "../components/PeriodSelector";
import { getRange, type RangeMode } from "../lib/dateRange";
import {
  groupByMonthAndDay,
  startOfMonth,
  toApiDate,
} from "../lib/groupTransactions";
import { totalsByCurrency } from "../lib/currencyTotals";

type CategoryLedgerData = {
  category: Category | null;
  transactions: Transaction[];
};

export function CategoryTransactionsPage() {
  const { categoryId } = useParams<{ categoryId: string }>();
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

  const { data, loading, setData } = useCachedQuery<CategoryLedgerData>(
    categoryId ? `category-ledger:${categoryId}:${fromStr}:${toStr}` : null,
    async () => {
      const [categories, transactions] = await Promise.all([
        api.getCategories(),
        api.getTransactions({ categoryId: categoryId!, from: fromStr, to: toStr }),
      ]);
      return {
        category: categories.find((c) => c._id === categoryId) ?? null,
        transactions,
      };
    },
    [categoryId, fromStr, toStr],
  );

  const category = data?.category ?? null;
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
        onClick={() => navigate("/categories")}
        className="btn-ghost mb-4"
      >
        ← Back to categories
      </button>

      <div className="mb-4">
        {category && (
          <p className="section-label mb-1 capitalize">{category.type} category</p>
        )}
        <h1 className="page-title">{category?.name ?? (loading ? " " : "Category")}</h1>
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
        <p className="muted text-sm">
          No transactions in this category for this period.
        </p>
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
