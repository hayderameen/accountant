import { useEffect, useMemo, useState, type FormEvent } from "react";
import { Link } from "react-router-dom";
import { api, type EntityWithBalances } from "../api/client";
import { EntityBalanceLines } from "../components/EntityBalanceLines";
import { LoanCurrencySummary } from "../components/LoanCurrencySummary";
import {
  SkeletonBlock,
  SkeletonList,
  SkeletonSummary,
} from "../components/Skeleton";
import { LoadingLabel } from "../components/LoadingLabel";
import { useAuth } from "../hooks/useAuth";
import { useCachedQuery } from "../hooks/useDataSync";
import { CURRENCIES, FALLBACK_CURRENCY } from "../lib/currencies";
import { flattenEntityBalances } from "../lib/loanTotals";

type Tab = "pending" | "takeback";

type LoansData = {
  pendingLoans: EntityWithBalances[];
  takeBack: EntityWithBalances[];
  allEntities: EntityWithBalances[];
};

export function LoansPage() {
  const { user } = useAuth();
  const defaultCurrency = user?.settings?.defaultCurrency ?? FALLBACK_CURRENCY;
  const [tab, setTab] = useState<Tab>("pending");
  const [name, setName] = useState("");
  const [entityDirection, setEntityDirection] = useState<
    "i_owe" | "they_owe_me"
  >("i_owe");
  const [initialAmount, setInitialAmount] = useState("");
  const [entityCurrency, setEntityCurrency] = useState(defaultCurrency);
  const [entityError, setEntityError] = useState("");
  const [submitting, setSubmitting] = useState(false);

  const tabDirection = tab === "pending" ? "i_owe" : "they_owe_me";

  const { data, loading, reload } = useCachedQuery<LoansData>(
    "loans",
    async () => {
      const [pendingLoans, takeBack, allEntities] = await Promise.all([
        api.getEntities("i_owe"),
        api.getEntities("they_owe_me"),
        api.getEntities(),
      ]);
      return { pendingLoans, takeBack, allEntities };
    },
  );

  const pendingLoans = data?.pendingLoans ?? [];
  const takeBack = data?.takeBack ?? [];
  const allEntities = data?.allEntities ?? [];

  const listEntities = useMemo(() => {
    const source = tab === "pending" ? pendingLoans : takeBack;
    // Active on this side, or fully settled (zero net) and created on this side.
    return source.filter(
      (e) =>
        e.balancesByCurrency.some((b) => b.balance > 0) ||
        (e.direction === tabDirection &&
          !(e.netByCurrency ?? []).some((b) => b.balance !== 0)),
    );
  }, [tab, tabDirection, pendingLoans, takeBack]);

  const pendingTotals = useMemo(
    () =>
      flattenEntityBalances(
        pendingLoans.filter((e) =>
          e.balancesByCurrency.some((b) => b.balance > 0),
        ),
      ),
    [pendingLoans],
  );

  const takeBackTotals = useMemo(
    () =>
      flattenEntityBalances(
        takeBack.filter((e) => e.balancesByCurrency.some((b) => b.balance > 0)),
      ),
    [takeBack],
  );

  useEffect(() => {
    setEntityCurrency(defaultCurrency);
  }, [defaultCurrency]);

  useEffect(() => {
    setName("");
    setEntityDirection(tabDirection);
    setInitialAmount("");
    setEntityError("");
  }, [tab, tabDirection]);

  const addEntity = async (e: FormEvent) => {
    e.preventDefault();
    const trimmedName = name.trim();
    const initialAmountCents = Math.round(parseFloat(initialAmount) * 100);
    if (!trimmedName || !initialAmountCents || initialAmountCents <= 0) return;
    setEntityError("");
    const duplicate = allEntities.some(
      (entity) =>
        entity.name.trim().toLocaleLowerCase() ===
        trimmedName.toLocaleLowerCase(),
    );
    if (duplicate) {
      setEntityError("An entity with this name already exists");
      return;
    }
    setSubmitting(true);
    try {
      await api.createEntity({
        name: trimmedName,
        direction: entityDirection,
        currency: entityCurrency,
        initialAmount: initialAmountCents,
      });
      setName("");
      setInitialAmount("");
      const targetTab = entityDirection === "i_owe" ? "pending" : "takeback";
      if (targetTab !== tab) setTab(targetTab);
      await reload();
    } catch (err) {
      setEntityError(
        err instanceof Error ? err.message : "Failed to add entity",
      );
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="fade-up">
      <h1 className="page-title mb-4">Loans</h1>

      <div className="mb-4 flex flex-wrap gap-2">
        <button
          type="button"
          onClick={() => setTab("pending")}
          className={`chip ${tab === "pending" ? "chip-active" : "chip-idle"}`}
        >
          Pending Loans
        </button>
        <button
          type="button"
          onClick={() => setTab("takeback")}
          className={`chip ${tab === "takeback" ? "chip-active" : "chip-idle"}`}
        >
          Money to Take Back
        </button>
      </div>

      {loading && (
        <div aria-label="Loading loans" role="status">
          <SkeletonSummary />
          <SkeletonSummary />
          <div className="panel mb-4 space-y-2 p-3">
            <SkeletonBlock className="block h-11 w-full rounded-xl" />
            <SkeletonBlock className="block h-3 w-40" />
            <SkeletonBlock className="block h-11 w-full rounded-xl" />
          </div>
          <SkeletonList count={4} subtitle={false} />
        </div>
      )}

      {!loading && (
        <>
          <LoanCurrencySummary
            title="Total remaining"
            totals={pendingTotals}
            variant="owed"
          />
          <LoanCurrencySummary
            title="Total owed to you"
            totals={takeBackTotals}
            variant="owedToYou"
          />

          <form
            onSubmit={addEntity}
            className="panel mb-4 space-y-2 p-3"
            aria-busy={submitting}
            inert={submitting ? true : undefined}
          >
            <p className="section-label">Add new loan</p>
            <div className="flex gap-2">
              <button
                type="button"
                onClick={() => setEntityDirection("i_owe")}
                className={`chip flex-1 ${
                  entityDirection === "i_owe" ? "chip-active" : "chip-idle"
                }`}
              >
                Loan taken
              </button>
              <button
                type="button"
                onClick={() => setEntityDirection("they_owe_me")}
                className={`chip flex-1 ${
                  entityDirection === "they_owe_me"
                    ? "chip-active"
                    : "chip-idle"
                }`}
              >
                Loan given
              </button>
            </div>
            <input
              value={name}
              onChange={(e) => {
                setName(e.target.value);
                setEntityError("");
              }}
              placeholder="Person or entity name"
              className="field text-sm"
              required
            />
            <select
              value={entityCurrency}
              onChange={(e) => setEntityCurrency(e.target.value)}
              className="field text-sm"
            >
              {CURRENCIES.map((c) => (
                <option key={c} value={c}>
                  {c}
                </option>
              ))}
            </select>
            <input
              type="number"
              min="0.01"
              step="0.01"
              value={initialAmount}
              onChange={(e) => setInitialAmount(e.target.value)}
              placeholder="Initial loan amount"
              className="field text-sm"
              required
            />
            {entityError && (
              <div
                role="alert"
                className="rounded-lg px-3 py-2 text-sm"
                style={{
                  color: "var(--color-red)",
                  background: "rgba(255,69,58,0.08)",
                  border: "1px solid rgba(255,69,58,0.18)",
                }}
              >
                {entityError}
              </div>
            )}
            <button
              type="submit"
              className="btn-primary text-sm"
              disabled={submitting}
            >
              {submitting ? (
                <LoadingLabel>Adding…</LoadingLabel>
              ) : entityDirection === "i_owe" ? (
                "Add loan taken"
              ) : (
                "Add loan given"
              )}
            </button>
          </form>

          <div className="space-y-2">
            {listEntities.length === 0 ? (
              <p className="text-mist text-sm">No entries yet.</p>
            ) : (
              listEntities.map((e) => (
                <Link key={e._id} to={`/loans/${e._id}`} className="list-row">
                  <p className="text-paper font-medium">{e.name}</p>
                  <EntityBalanceLines
                    balances={e.balancesByCurrency}
                    variant={tab === "pending" ? "owed" : "owedToYou"}
                  />
                </Link>
              ))
            )}
          </div>
        </>
      )}
    </div>
  );
}
