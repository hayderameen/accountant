import { useEffect, useState, type FormEvent } from "react";
import { createPortal } from "react-dom";
import { LoadingLabel } from "./LoadingLabel";

export interface EditEntryValues {
  memo: string;
  /** Cents; only present when amount/date editing is allowed */
  amount?: number;
  /** ISO string; only present when amount/date editing is allowed */
  date?: string;
}

interface EditEntrySheetProps {
  title: string;
  subtitle?: string;
  memo?: string;
  /** Enables amount + date fields */
  editAmountAndDate?: boolean;
  amount?: number;
  currency?: string;
  date?: string;
  /** Shown when amount/date are locked, to explain why */
  lockedNote?: string;
  onSave: (values: EditEntryValues) => Promise<void>;
  onClose: () => void;
}

function toDateInput(iso: string): string {
  const d = new Date(iso);
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/** Keep the original time of day, change only the calendar date. */
function withDate(originalIso: string, dateInput: string): string {
  const original = new Date(originalIso);
  const [y, m, d] = dateInput.split("-").map(Number);
  const next = new Date(original);
  next.setFullYear(y, m - 1, d);
  return next.toISOString();
}

export function EditEntrySheet({
  title,
  subtitle,
  memo: initialMemo = "",
  editAmountAndDate,
  amount: initialAmount,
  currency,
  date: initialDate,
  lockedNote,
  onSave,
  onClose,
}: EditEntrySheetProps) {
  const [memo, setMemo] = useState(initialMemo);
  const [amount, setAmount] = useState(
    initialAmount != null ? (initialAmount / 100).toFixed(2) : "",
  );
  const [date, setDate] = useState(initialDate ? toDateInput(initialDate) : "");
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !saving) onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose, saving]);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setError("");
    const values: EditEntryValues = { memo };
    if (editAmountAndDate) {
      const cents = Math.round(parseFloat(amount) * 100);
      if (!cents || cents <= 0) {
        setError("Enter a valid amount");
        return;
      }
      if (!date) {
        setError("Pick a date");
        return;
      }
      if (cents !== initialAmount) values.amount = cents;
      if (initialDate && date !== toDateInput(initialDate)) {
        values.date = withDate(initialDate, date);
      }
    }
    setSaving(true);
    try {
      await onSave(values);
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to save");
    } finally {
      setSaving(false);
    }
  };

  return createPortal(
    <div
      className="fixed inset-0 z-50 flex items-end justify-center sm:items-center"
      style={{ background: "rgba(0,0,0,0.55)" }}
      onClick={() => !saving && onClose()}
      role="presentation"
    >
      <form
        role="dialog"
        aria-modal="true"
        aria-label={title}
        onSubmit={submit}
        onClick={(e) => e.stopPropagation()}
        className="panel fade-up m-3 w-full max-w-md space-y-3 p-4"
        style={{ background: "rgba(28,28,30,0.96)" }}
        aria-busy={saving}
        inert={saving ? true : undefined}
      >
        <div>
          <p className="text-paper font-semibold">{title}</p>
          {subtitle && (
            <p className="mt-0.5 text-xs text-[var(--color-mist)]">{subtitle}</p>
          )}
        </div>

        {editAmountAndDate && (
          <div className="grid grid-cols-2 gap-2">
            <label className="space-y-1">
              <span className="section-label">
                Amount{currency ? ` (${currency})` : ""}
              </span>
              <input
                type="number"
                inputMode="decimal"
                step="0.01"
                min="0.01"
                value={amount}
                onChange={(e) => setAmount(e.target.value)}
                className="field"
                required
              />
            </label>
            <label className="space-y-1">
              <span className="section-label">Date</span>
              <input
                type="date"
                value={date}
                onChange={(e) => setDate(e.target.value)}
                className="field"
                required
              />
            </label>
          </div>
        )}

        <label className="block space-y-1">
          <span className="section-label">Memo</span>
          <input
            type="text"
            value={memo}
            onChange={(e) => setMemo(e.target.value)}
            placeholder="Add a memo"
            className="field"
            autoFocus
          />
        </label>

        {!editAmountAndDate && lockedNote && (
          <p className="text-xs text-[var(--color-mist)]">{lockedNote}</p>
        )}

        {error && (
          <div
            role="alert"
            className="rounded-lg px-3 py-2 text-sm"
            style={{
              color: "var(--color-red)",
              background: "rgba(255,69,58,0.08)",
              border: "1px solid rgba(255,69,58,0.18)",
            }}
          >
            {error}
          </div>
        )}

        <div className="flex gap-2">
          <button
            type="button"
            onClick={onClose}
            className="btn-ghost flex-1"
            disabled={saving}
          >
            Cancel
          </button>
          <button type="submit" className="btn-primary flex-1" disabled={saving}>
            {saving ? <LoadingLabel>Saving…</LoadingLabel> : "Save"}
          </button>
        </div>
      </form>
    </div>,
    document.body,
  );
}
