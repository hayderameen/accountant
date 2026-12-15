import { useEffect, useMemo, useState, type FormEvent, type ReactNode } from "react";
import { useNavigate } from "react-router-dom";
import {
  api,
  formatMoney,
  type Account,
  type Category,
  type EntityWithBalances,
} from "../api/client";
import { useAuth } from "../hooks/useAuth";
import { useCachedQuery } from "../hooks/useDataSync";
import { CURRENCIES, FALLBACK_CURRENCY } from "../lib/currencies";
import { balanceForCurrency, owedCurrenciesFromEntities } from "../lib/loanTotals";
import { SkeletonForm } from "../components/Skeleton";
import { LoadingLabel } from "../components/LoadingLabel";

type AddType = "expense" | "income" | "transfer" | "repayment";

type StepId =
  | "account"
  | "toAccount"
  | "category"
  | "currency"
  | "loan"
  | "entity"
  | "amount"
  | "details";

type EntitiesData = {
  pendingLoans: EntityWithBalances[];
  takeBack: EntityWithBalances[];
};

const TYPES: [AddType, string][] = [
  ["expense", "Expense"],
  ["income", "Income"],
  ["transfer", "Transfer"],
  ["repayment", "Repayment"],
];

const STEP_TITLES: Record<StepId, string> = {
  account: "Account",
  toAccount: "To account",
  category: "Category",
  currency: "Currency",
  loan: "Pending loan",
  entity: "Who repaid you?",
  amount: "Amount",
  details: "Memo",
};

const STEP_PROMPTS: Partial<Record<StepId, string>> = {
  account: "Which account?",
  toAccount: "Transfer to which account?",
  category: "Pick a category",
  currency: "Which currency?",
  loan: "Is this paying back a loan?",
  entity: "Who repaid you?",
  amount: "How much?",
  details: "Add a memo (optional)",
};

function OptionTile({
  selected,
  onClick,
  children,
  meta,
}: {
  selected?: boolean;
  onClick: () => void;
  children: ReactNode;
  meta?: ReactNode;
}) {
  return (
    <button
      type="button"
      className="option-tile"
      aria-pressed={selected ? true : false}
      onClick={onClick}
    >
      <span className="truncate" style={{ maxWidth: "100%" }}>
        {children}
      </span>
      {meta && <span className="option-tile-meta">{meta}</span>}
    </button>
  );
}

function ErrorBox({ children }: { children: ReactNode }) {
  return (
    <div
      role="alert"
      className="rounded-lg px-3 py-2 text-sm"
      style={{
        color: "var(--color-red)",
        background: "rgba(248,113,113,0.08)",
        border: "1px solid rgba(248,113,113,0.18)",
      }}
    >
      {children}
    </div>
  );
}

export function AddPage() {
  const navigate = useNavigate();
  const { user } = useAuth();
  const defaultCurrency = user?.settings?.defaultCurrency ?? FALLBACK_CURRENCY;
  const [type, setType] = useState<AddType>("expense");
  const [step, setStep] = useState<StepId>("account");
  const [reached, setReached] = useState<Set<StepId>>(() => new Set());
  const [accountId, setAccountId] = useState("");
  const [toAccountId, setToAccountId] = useState("");
  const [categoryId, setCategoryId] = useState("");
  const [amount, setAmount] = useState("");
  const [memo, setMemo] = useState("");
  const [currency, setCurrency] = useState(defaultCurrency);
  const [entityId, setEntityId] = useState("");
  const [newAccountName, setNewAccountName] = useState("");
  const [error, setError] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [creatingAccount, setCreatingAccount] = useState(false);

  const needsEntities = type === "expense" || type === "repayment";
  const needsCategories = type === "expense" || type === "income";
  const catType = type === "income" ? "income" : "expense";

  const {
    data: accountsData,
    loading: loadingAccounts,
    setData: setAccountsData,
  } = useCachedQuery<Account[]>("accounts", () => api.getAccounts());
  const accounts = accountsData ?? [];

  const { data: categoriesData, loading: loadingCategories } = useCachedQuery<
    Category[]
  >(
    needsCategories ? `categories:${catType}` : null,
    () => api.getCategories(catType),
    [catType, needsCategories],
  );
  const categories = needsCategories ? (categoriesData ?? []) : [];

  const { data: entitiesData, loading: loadingEntities } =
    useCachedQuery<EntitiesData>(
      needsEntities ? "add:entities" : null,
      async () => {
        const [pendingLoans, takeBack] = await Promise.all([
          api.getEntities("i_owe"),
          api.getEntities("they_owe_me"),
        ]);
        return { pendingLoans, takeBack };
      },
      [needsEntities],
    );
  const pendingLoans = entitiesData?.pendingLoans ?? [];
  const takeBack = entitiesData?.takeBack ?? [];

  useEffect(() => {
    setCurrency(defaultCurrency);
  }, [defaultCurrency]);

  // Fresh wizard whenever the type changes
  useEffect(() => {
    setStep("account");
    setReached(new Set());
    setToAccountId("");
    setCategoryId("");
    setEntityId("");
    setAmount("");
    setMemo("");
    setError("");
    setCurrency(defaultCurrency);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [type]);

  const repaymentCurrencies = owedCurrenciesFromEntities(takeBack);
  const takeBackForCurrency = takeBack.filter(
    (e) => balanceForCurrency(e, currency) > 0,
  );
  const pendingForCurrency = pendingLoans.filter(
    (e) => balanceForCurrency(e, currency) > 0,
  );

  const currencyOptions = useMemo(() => {
    if (type === "repayment") return repaymentCurrencies;
    return [defaultCurrency, ...CURRENCIES.filter((c) => c !== defaultCurrency)];
  }, [type, repaymentCurrencies, defaultCurrency]);

  const steps = useMemo<StepId[]>(() => {
    if (type === "transfer")
      return ["account", "toAccount", "currency", "amount", "details"];
    if (type === "repayment")
      return ["account", "currency", "entity", "amount", "details"];
    if (type === "income")
      return ["account", "category", "currency", "amount", "details"];
    return [
      "account",
      "category",
      "currency",
      ...(pendingForCurrency.length > 0 ? (["loan"] as const) : []),
      "amount",
      "details",
    ];
  }, [type, pendingForCurrency.length]);

  const selectedTakeBack = takeBack.find((e) => e._id === entityId);
  const selectedPending = pendingLoans.find((e) => e._id === entityId);
  const maxAmountCents =
    type === "repayment" && selectedTakeBack
      ? balanceForCurrency(selectedTakeBack, currency)
      : type === "expense" && selectedPending
        ? balanceForCurrency(selectedPending, currency)
        : undefined;

  const amountCents = Math.round(parseFloat(amount) * 100);

  const amountError = (): string => {
    if (!amountCents || amountCents <= 0) return "Enter a valid amount";
    if (maxAmountCents !== undefined && amountCents > maxAmountCents) {
      return type === "repayment"
        ? `Cannot repay more than ${formatMoney(maxAmountCents, currency)} owed`
        : `Cannot pay more than ${formatMoney(maxAmountCents, currency)} remaining`;
    }
    return "";
  };

  const isStepValid = (id: StepId): boolean => {
    switch (id) {
      case "account":
        return accounts.some((a) => a._id === accountId);
      case "toAccount":
        return Boolean(toAccountId) && toAccountId !== accountId;
      case "category":
        return !categoryId || categories.some((c) => c._id === categoryId);
      case "currency":
        return currencyOptions.includes(currency);
      case "loan":
        return !entityId || pendingForCurrency.some((e) => e._id === entityId);
      case "entity":
        return takeBackForCurrency.some((e) => e._id === entityId);
      case "amount":
        return amountError() === "";
      case "details":
        return true;
    }
  };

  // Picks update state first; advancing runs after the re-render so the
  // validity checks (and the step list, e.g. the loan step) see fresh values.
  const [pendingAdvance, setPendingAdvance] = useState<StepId | null>(null);
  const complete = (id: StepId) => setPendingAdvance(id);

  /** Mark a step done, then jump to the first later step that still needs input. */
  const advanceFrom = (id: StepId) => {
    const done = new Set(reached);
    done.add(id);
    setReached(done);
    setError("");
    const from = steps.indexOf(id);
    const next = steps
      .slice(from + 1)
      .find((s) => s === "details" || !done.has(s) || !isStepValid(s));
    setStep(next ?? "details");
  };

  const pickCurrency = (c: string) => {
    if (c !== currency) {
      setCurrency(c);
      setEntityId("");
      // Loan / entity choices depend on currency
      const next = new Set(reached);
      next.delete("loan");
      next.delete("entity");
      setReached(next);
    }
    complete("currency");
  };

  useEffect(() => {
    if (!pendingAdvance) return;
    setPendingAdvance(null);
    advanceFrom(pendingAdvance);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pendingAdvance]);

  // If the current step disappears (e.g. no pending loans), resume at the first open one
  useEffect(() => {
    if (steps.includes(step)) return;
    setStep(
      steps.find((s) => s === "details" || !reached.has(s) || !isStepValid(s)) ??
        "details",
    );
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [steps, step]);

  const createAccount = async () => {
    if (!newAccountName.trim()) return;
    setCreatingAccount(true);
    try {
      const account = await api.createAccount({ name: newAccountName.trim() });
      setAccountsData((prev) => [...(prev ?? []), account]);
      setAccountId(account._id);
      setNewAccountName("");
    } finally {
      setCreatingAccount(false);
    }
  };

  const onAmountNext = (e: FormEvent) => {
    e.preventDefault();
    const message = amountError();
    if (message) {
      setError(message);
      return;
    }
    complete("amount");
  };

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setError("");

    const invalid = steps.find((s) => s !== "details" && !isStepValid(s));
    if (invalid) {
      setError(
        invalid === "amount" ? amountError() : `Choose ${STEP_TITLES[invalid].toLowerCase()}`,
      );
      setStep(invalid);
      return;
    }

    setSubmitting(true);
    try {
      if (type === "repayment") {
        await api.createLoanTransaction({
          entityId,
          type: "repayment_received",
          amount: amountCents,
          currency,
          accountId,
          memo: memo.trim() || undefined,
        });
      } else {
        await api.createTransaction({
          type,
          amount: amountCents,
          date: new Date().toISOString(),
          accountId,
          categoryId: categoryId || undefined,
          toAccountId: type === "transfer" ? toAccountId : undefined,
          entityId: type === "expense" && entityId ? entityId : undefined,
          currency,
          memo: memo.trim() || undefined,
        });
      }
      navigate("/");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to save");
    } finally {
      setSubmitting(false);
    }
  };

  const accountName = (id: string) =>
    accounts.find((a) => a._id === id)?.name ?? "—";

  const summaryValue = (id: StepId): string => {
    switch (id) {
      case "account":
      case "toAccount":
        return accountName(id === "account" ? accountId : toAccountId);
      case "category":
        return categories.find((c) => c._id === categoryId)?.name ?? "No category";
      case "currency":
        return currency;
      case "loan":
        return selectedPending?.name ?? "Not a loan payment";
      case "entity":
        return selectedTakeBack?.name ?? "—";
      case "amount":
        return amountCents > 0 ? formatMoney(amountCents, currency) : "—";
      case "details":
        return memo;
    }
  };

  const renderStepBody = (id: StepId): ReactNode => {
    switch (id) {
      case "account":
        return (
          <div className="grid grid-cols-2 gap-2">
            {accounts.map((a) => (
              <OptionTile
                key={a._id}
                selected={a._id === accountId}
                onClick={() => {
                  setAccountId(a._id);
                  if (a._id === toAccountId) setToAccountId("");
                  complete("account");
                }}
                meta={formatMoney(a.balance, a.currency || defaultCurrency)}
              >
                {a.name}
              </OptionTile>
            ))}
          </div>
        );
      case "toAccount": {
        const options = accounts.filter((a) => a._id !== accountId);
        return options.length === 0 ? (
          <p className="muted text-sm">
            Add another account to make a transfer.
          </p>
        ) : (
          <div className="grid grid-cols-2 gap-2">
            {options.map((a) => (
              <OptionTile
                key={a._id}
                selected={a._id === toAccountId}
                onClick={() => {
                  setToAccountId(a._id);
                  complete("toAccount");
                }}
                meta={formatMoney(a.balance, a.currency || defaultCurrency)}
              >
                {a.name}
              </OptionTile>
            ))}
          </div>
        );
      }
      case "category":
        return (
          <div className="grid grid-cols-2 gap-2">
            {categories.map((c) => (
              <OptionTile
                key={c._id}
                selected={c._id === categoryId}
                onClick={() => {
                  setCategoryId(c._id);
                  complete("category");
                }}
              >
                {c.name}
              </OptionTile>
            ))}
            <OptionTile
              selected={reached.has("category") && !categoryId}
              onClick={() => {
                setCategoryId("");
                complete("category");
              }}
              meta="Skip"
            >
              No category
            </OptionTile>
          </div>
        );
      case "currency":
        return currencyOptions.length === 0 ? (
          <p className="muted text-sm">Nobody owes you money right now.</p>
        ) : (
          <div className="grid grid-cols-3 gap-2">
            {currencyOptions.map((c) => (
              <OptionTile
                key={c}
                selected={c === currency}
                onClick={() => pickCurrency(c)}
              >
                {c}
              </OptionTile>
            ))}
          </div>
        );
      case "loan":
        return (
          <div className="grid grid-cols-2 gap-2">
            <OptionTile
              selected={reached.has("loan") && !entityId}
              onClick={() => {
                setEntityId("");
                complete("loan");
              }}
              meta="Regular expense"
            >
              No
            </OptionTile>
            {pendingForCurrency.map((e) => (
              <OptionTile
                key={e._id}
                selected={e._id === entityId}
                onClick={() => {
                  setEntityId(e._id);
                  complete("loan");
                }}
                meta={`${formatMoney(balanceForCurrency(e, currency), currency)} left`}
              >
                {e.name}
              </OptionTile>
            ))}
          </div>
        );
      case "entity":
        return takeBackForCurrency.length === 0 ? (
          <p className="muted text-sm">Nobody owes you {currency}.</p>
        ) : (
          <div className="grid grid-cols-2 gap-2">
            {takeBackForCurrency.map((e) => (
              <OptionTile
                key={e._id}
                selected={e._id === entityId}
                onClick={() => {
                  setEntityId(e._id);
                  complete("entity");
                }}
                meta={`${formatMoney(balanceForCurrency(e, currency), currency)} owed`}
              >
                {e.name}
              </OptionTile>
            ))}
          </div>
        );
      case "amount":
        return (
          <form onSubmit={onAmountNext} className="space-y-2">
            <div className="flex items-center gap-2">
              <span className="section-label shrink-0">{currency}</span>
              <input
                type="number"
                inputMode="decimal"
                step="0.01"
                min="0.01"
                max={maxAmountCents ? maxAmountCents / 100 : undefined}
                placeholder="0.00"
                value={amount}
                onChange={(e) => {
                  setAmount(e.target.value);
                  setError("");
                }}
                className="field tabular-nums"
                style={{ fontSize: "1.4rem", fontWeight: 600 }}
                autoFocus
              />
            </div>
            {maxAmountCents !== undefined && (
              <button
                type="button"
                className="chip chip-idle"
                onClick={() => setAmount((maxAmountCents / 100).toFixed(2))}
              >
                Max {formatMoney(maxAmountCents, currency)}
              </button>
            )}
            {error && <ErrorBox>{error}</ErrorBox>}
            <button type="submit" className="btn-primary">
              Next
            </button>
          </form>
        );
      case "details":
        return (
          <form
            onSubmit={onSubmit}
            className="space-y-3"
            aria-busy={submitting}
            inert={submitting ? true : undefined}
          >
            <input
              type="text"
              placeholder="Memo"
              value={memo}
              onChange={(e) => setMemo(e.target.value)}
              className="field"
              autoFocus
            />
            {error && <ErrorBox>{error}</ErrorBox>}
            <button type="submit" className="btn-primary" disabled={submitting}>
              {submitting ? (
                <LoadingLabel>Saving…</LoadingLabel>
              ) : (
                `Save ${amountCents > 0 ? formatMoney(amountCents, currency) : ""}`.trim()
              )}
            </button>
          </form>
        );
    }
  };

  const dataLoading =
    loadingAccounts ||
    (needsEntities && loadingEntities) ||
    (needsCategories && loadingCategories);

  const currentIndex = Math.max(0, steps.indexOf(step));

  return (
    <div className="fade-up">
      <h1 className="page-title mb-4">Add</h1>

      <div className="mb-4 flex flex-wrap gap-2">
        {TYPES.map(([t, label]) => (
          <button
            key={t}
            type="button"
            onClick={() => setType(t)}
            className={`chip ${type === t ? "chip-active" : "chip-idle"}`}
          >
            {label}
          </button>
        ))}
      </div>

      {type === "repayment" && (
        <p className="mb-4 text-sm text-[var(--color-mist)]">
          Record money someone paid back. Does not count as income.
        </p>
      )}

      {dataLoading ? (
        <SkeletonForm fields={4} />
      ) : accounts.length === 0 ? (
        <div
          className="panel mb-4 space-y-2 p-3"
          aria-busy={creatingAccount}
          inert={creatingAccount ? true : undefined}
        >
          <p className="text-sm text-[var(--color-mist)]">Create your first account</p>
          <div className="flex gap-2">
            <input
              value={newAccountName}
              onChange={(e) => setNewAccountName(e.target.value)}
              placeholder="e.g. Cash"
              className="field flex-1 text-sm"
            />
            <button
              type="button"
              onClick={createAccount}
              disabled={creatingAccount}
              className="btn-ghost shrink-0"
            >
              {creatingAccount ? <LoadingLabel>Adding…</LoadingLabel> : "Add"}
            </button>
          </div>
        </div>
      ) : (
        <div className="space-y-2">
          <div
            className="mb-3 flex gap-1"
            aria-label={`Step ${currentIndex + 1} of ${steps.length}`}
          >
            {steps.map((s, i) => (
              <span
                key={s}
                className="h-1 flex-1 rounded-full"
                style={{
                  background:
                    i <= currentIndex
                      ? "var(--color-sage)"
                      : "rgba(255,255,255,0.1)",
                  transition: "background 160ms ease",
                }}
              />
            ))}
          </div>

          {steps.map((s, i) => {
            if (s === step) {
              return (
                <section key={s} className="panel fade-up space-y-3 p-3">
                  <p className="section-label">
                    Step {i + 1} of {steps.length} · {STEP_PROMPTS[s]}
                  </p>
                  {renderStepBody(s)}
                  {error && s !== "amount" && s !== "details" && (
                    <ErrorBox>{error}</ErrorBox>
                  )}
                </section>
              );
            }
            if (!reached.has(s)) return null;
            return (
              <button
                key={s}
                type="button"
                className="step-summary"
                onClick={() => {
                  setError("");
                  setStep(s);
                }}
              >
                <span className="section-label">{STEP_TITLES[s]}</span>
                <span className="flex min-w-0 items-center gap-2">
                  <span
                    className="truncate"
                    style={{ fontSize: "0.88rem", fontWeight: 550, color: "var(--color-paper)" }}
                  >
                    {summaryValue(s)}
                  </span>
                  <span style={{ fontSize: "0.74rem", color: "var(--color-sage-bright)" }}>
                    Change
                  </span>
                </span>
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
}
