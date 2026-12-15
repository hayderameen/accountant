import { useEffect, useMemo, useState, type FormEvent } from "react";
import { useNavigate, useParams } from "react-router-dom";
import {
  api,
  formatMoney,
  type Account,
  type CurrencyBalance,
  type Entity,
  type EntityActivityItem,
} from "../api/client";
import { ActivityMonthSummary } from "../components/ActivityMonthSummary";
import { EntityBalanceLines } from "../components/EntityBalanceLines";
import { LoanActivityItem } from "../components/LoanActivityItem";
import { SkeletonLoanDetail } from "../components/Skeleton";
import { LoadingLabel } from "../components/LoadingLabel";
import { useAuth } from "../hooks/useAuth";
import { useCachedQuery } from "../hooks/useDataSync";
import { CURRENCIES, FALLBACK_CURRENCY } from "../lib/currencies";
import { groupActivityByMonthAndDay } from "../lib/groupActivity";

type Action = "take" | "give" | "pay_back" | "receive";

function balanceParts(
  balances: CurrencyBalance[],
  currency: string,
): { net: number; theyOweMe: number; iOwe: number } {
  const row = balances.find((b) => b.currency === currency);
  if (!row) return { net: 0, theyOweMe: 0, iOwe: 0 };
  return {
    net: row.balance,
    theyOweMe: row.theyOweMe ?? (row.balance > 0 ? row.balance : 0),
    iOwe: row.iOwe ?? (row.balance < 0 ? Math.abs(row.balance) : 0),
  };
}

type EntityDetailData = {
  entity: Entity;
  activity: EntityActivityItem[];
  balances: CurrencyBalance[];
  accounts: Account[];
};

export function EntityLoanDetailPage() {
  const { entityId } = useParams<{ entityId: string }>();
  const navigate = useNavigate();
  const { user } = useAuth();
  const defaultCurrency = user?.settings?.defaultCurrency ?? FALLBACK_CURRENCY;
  const [action, setAction] = useState<Action>("receive");
  const [currency, setCurrency] = useState(defaultCurrency);
  const [accountId, setAccountId] = useState("");
  const [amount, setAmount] = useState("");
  const [memo, setMemo] = useState("");
  const [error, setError] = useState("");
  const [submitting, setSubmitting] = useState(false);

  const { data, loading, reload, setData } = useCachedQuery<EntityDetailData>(
    entityId ? `loan-detail:${entityId}` : null,
    async () => {
      const [activityData, accounts] = await Promise.all([
        api.getEntityActivity(entityId!),
        api.getAccounts(),
      ]);
      const balances = activityData.summary.byCurrency.map((row) => ({
        currency: row.currency,
        balance: row.balance ?? (row.remaining != null ? -row.remaining : 0),
        theyOweMe: row.theyOweMe,
        iOwe: row.iOwe ?? row.remaining,
      }));
      return {
        entity: activityData.entity,
        activity: activityData.activity,
        balances,
        accounts,
      };
    },
    [entityId],
  );

  const entity = data?.entity ?? null;
  const activity = data?.activity ?? [];
  const balances = data?.balances ?? [];
  const accounts = data?.accounts ?? [];

  useEffect(() => {
    if (accounts[0]) setAccountId((current) => current || accounts[0]._id);
  }, [accounts]);

  useEffect(() => {
    if (entity?.currency) setCurrency(entity.currency);
  }, [entity?.currency]);

  const months = useMemo(() => groupActivityByMonthAndDay(activity), [activity]);

  const { net } = balanceParts(balances, currency);
  const needsAccount = action === "pay_back" || action === "receive";
  // Cap repayments to the net position, not gross ledger totals
  const maxRepayCents =
    action === "pay_back" && net < 0
      ? Math.abs(net)
      : action === "receive" && net > 0
        ? net
        : action === "pay_back" || action === "receive"
          ? 0
          : undefined;

  const currencyOptions = useMemo(() => {
    if (action === "pay_back") {
      return balances.filter((b) => b.balance < 0).map((b) => b.currency);
    }
    if (action === "receive") {
      return balances.filter((b) => b.balance > 0).map((b) => b.currency);
    }
    return CURRENCIES;
  }, [action, balances]);

  useEffect(() => {
    if (action !== "pay_back" && action !== "receive") return;
    if (currencyOptions.length > 0 && !currencyOptions.includes(currency)) {
      setCurrency(currencyOptions[0]);
    }
  }, [action, currencyOptions, currency]);

  useEffect(() => {
    const canPayBack = balances.some((b) => b.balance < 0);
    const canReceive = balances.some((b) => b.balance > 0);
    if (action === "pay_back" && !canPayBack) setAction("take");
    if (action === "receive" && !canReceive) setAction("give");
  }, [balances, action]);

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (!entityId || !entity) return;
    setError("");

    const amountCents = Math.round(parseFloat(amount) * 100);
    if (!amountCents || amountCents <= 0) {
      setError("Enter a valid amount");
      return;
    }

    if (needsAccount && !accountId) {
      setError("Select an account");
      return;
    }
    if (
      action === "pay_back" &&
      maxRepayCents != null &&
      amountCents > maxRepayCents
    ) {
      setError(`Cannot pay more than ${formatMoney(maxRepayCents, currency)}`);
      return;
    }
    if (
      action === "receive" &&
      maxRepayCents != null &&
      amountCents > maxRepayCents
    ) {
      setError(
        `Cannot receive more than ${formatMoney(maxRepayCents, currency)}`,
      );
      return;
    }

    setSubmitting(true);
    try {
      if (action === "give") {
        await api.createLoanTransaction({
          entityId,
          type: "loan_given",
          amount: amountCents,
          currency,
          accountId: accountId || undefined,
          memo: memo || undefined,
        });
      } else if (action === "receive") {
        await api.createLoanTransaction({
          entityId,
          type: "repayment_received",
          amount: amountCents,
          currency,
          accountId,
          memo: memo || undefined,
        });
      } else if (action === "take") {
        await api.createManualObligation(
          entityId,
          amountCents,
          currency,
          memo.trim() || undefined,
        );
      } else {
        await api.createTransaction({
          type: "expense",
          amount: amountCents,
          date: new Date().toISOString(),
          accountId,
          entityId,
          currency,
          memo: memo || undefined,
        });
      }
      setAmount("");
      setMemo("");
      await reload();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to save");
    } finally {
      setSubmitting(false);
    }
  };

  if (loading) return <SkeletonLoanDetail />;
  if (!entity) return <p className="text-sm text-[var(--color-mist)]">Not found.</p>;

  const netBalances = balances.filter((b) => b.balance !== 0);
  const netLabel =
    netBalances.length === 0
      ? "Settled"
      : netBalances.every((b) => b.balance < 0)
        ? "You owe"
        : netBalances.every((b) => b.balance > 0)
          ? "They owe you"
          : "Net balance";
  const netVariant =
    netBalances.length > 0 && netBalances.every((b) => b.balance < 0)
      ? "owed"
      : "owedToYou";
  const displayBalances = netBalances.map((b) => ({
    currency: b.currency,
    balance: Math.abs(b.balance),
  }));

  const canPayBack = balances.some((b) => b.balance < 0);
  const canReceive = balances.some((b) => b.balance > 0);

  const actions: { id: Action; label: string }[] = [
    ...(canReceive ? [{ id: "receive" as const, label: "They repaid" }] : []),
    ...(canPayBack ? [{ id: "pay_back" as const, label: "I paid back" }] : []),
    { id: "give", label: "I lent more" },
    { id: "take", label: "I borrowed" },
  ];

  return (
    <div className="fade-up">
      <button
        type="button"
        onClick={() => navigate("/loans")}
        className="btn-ghost mb-4"
      >
        ← Back to loans
      </button>

      <div className="mb-4 flex items-start justify-between gap-3">
        <h1 className="page-title">{entity.name}</h1>
        <div className="text-right">
          <p className="section-label mb-1">{netLabel}</p>
          {displayBalances.length === 0 ? (
            <span style={{ fontSize: "0.85rem", color: "var(--color-mist)" }}>
              —
            </span>
          ) : netBalances.some((b) => b.balance > 0) &&
            netBalances.some((b) => b.balance < 0) ? (
            <div className="space-y-0.5 text-right">
              {netBalances.map((b) => (
                <p
                  key={b.currency}
                  className="tabular-nums"
                  style={{
                    fontSize: "0.88rem",
                    fontWeight: 600,
                    color:
                      b.balance < 0 ? "var(--color-red)" : "var(--color-green)",
                  }}
                >
                  {b.balance < 0 ? "You owe " : "They owe "}
                  {formatMoney(Math.abs(b.balance), b.currency)}
                </p>
              ))}
            </div>
          ) : (
            <EntityBalanceLines
              balances={displayBalances}
              variant={netVariant}
            />
          )}
        </div>
      </div>

      <form
        onSubmit={onSubmit}
        className="panel mb-4 space-y-2 p-3"
        aria-busy={submitting}
        inert={submitting ? true : undefined}
      >
        <p className="section-label">Record activity</p>
        <div className="flex flex-wrap gap-2">
          {actions.map((item) => (
            <button
              key={item.id}
              type="button"
              onClick={() => setAction(item.id)}
              className={`chip ${action === item.id ? "chip-active" : "chip-idle"}`}
            >
              {item.label}
            </button>
          ))}
        </div>
        <select
          value={currency}
          onChange={(e) => setCurrency(e.target.value)}
          className="field text-sm"
        >
          {currencyOptions.length === 0 ? (
            <option value="">No amounts owed</option>
          ) : (
            currencyOptions.map((c) => (
              <option key={c} value={c}>
                {c}
              </option>
            ))
          )}
        </select>
        {(needsAccount || action === "give") && (
          <select
            value={accountId}
            onChange={(e) => setAccountId(e.target.value)}
            className="field text-sm"
            required={needsAccount}
          >
            <option value="">
              {needsAccount ? "Account" : "Account (optional)"}
            </option>
            {accounts.map((a) => (
              <option key={a._id} value={a._id}>
                {a.name}
              </option>
            ))}
          </select>
        )}
        <input
          type="number"
          step="0.01"
          min="0.01"
          max={maxRepayCents ? maxRepayCents / 100 : undefined}
          placeholder="Amount"
          value={amount}
          onChange={(e) => setAmount(e.target.value)}
          className="field text-sm"
          required
        />
        {maxRepayCents !== undefined && maxRepayCents > 0 && (
          <p className="text-xs text-[var(--color-mist)]">
            Max {formatMoney(maxRepayCents, currency)}
          </p>
        )}
        <input
          type="text"
          placeholder="Memo (optional)"
          value={memo}
          onChange={(e) => setMemo(e.target.value)}
          className="field text-sm"
        />
        {error && (
          <div
            className="rounded-lg px-3 py-2 text-sm"
            style={{
              color: "var(--color-red)",
              background: "rgba(248,113,113,0.08)",
              border: "1px solid rgba(248,113,113,0.18)",
            }}
          >
            {error}
          </div>
        )}
        <button type="submit" className="btn-primary text-sm" disabled={submitting}>
          {submitting ? <LoadingLabel>Saving…</LoadingLabel> : "Save"}
        </button>
      </form>

      {months.map((month) => (
        <section key={month.key} className="mb-6">
          <ActivityMonthSummary
            title={month.label}
            byCurrency={month.byCurrency}
          />
          <div className="mt-3 space-y-4">
            {month.days.map((day) => (
              <div key={day.key}>
                <p className="section-label mb-2">{day.label}</p>
                <div className="space-y-2">
                  {day.items.map((item) => (
                    <LoanActivityItem
                      key={item._id}
                      item={item}
                      onUpdated={(memo) =>
                        setData((prev) =>
                          prev
                            ? {
                                ...prev,
                                activity: prev.activity.map((a) =>
                                  a._id === item._id
                                    ? { ...a, memo: memo || undefined }
                                    : a,
                                ),
                              }
                            : prev,
                        )
                      }
                    />
                  ))}
                </div>
              </div>
            ))}
          </div>
        </section>
      ))}
    </div>
  );
}
