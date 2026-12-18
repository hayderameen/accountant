import { useState, useEffect, type FormEvent } from "react";
import { useAuth } from "../hooks/useAuth";
import { api } from "../api/client";
import { LoadingLabel } from "../components/LoadingLabel";

import { CURRENCIES, FALLBACK_CURRENCY } from "../lib/currencies";

export function SettingsPage() {
  const { user, refreshUser } = useAuth();
  const [currency, setCurrency] = useState(
    user?.settings?.defaultCurrency ?? FALLBACK_CURRENCY,
  );
  const [runAutomationsOnImport, setRunAutomationsOnImport] = useState(
    user?.settings?.runAutomationsOnImport ?? false,
  );
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState("");

  useEffect(() => {
    if (user?.settings) {
      setCurrency(user.settings.defaultCurrency);
      setRunAutomationsOnImport(user.settings.runAutomationsOnImport);
    }
  }, [user]);

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setMessage("");
    try {
      await api.updateSettings({
        defaultCurrency: currency,
        runAutomationsOnImport,
      });
      await refreshUser();
      setMessage("Saved");
    } catch (err) {
      setMessage(err instanceof Error ? err.message : "Failed to save");
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="fade-up">
      <h1 className="page-title mb-4">Settings</h1>
      <form
        onSubmit={onSubmit}
        className="panel space-y-4 p-3"
        aria-busy={saving}
        inert={saving ? true : undefined}
      >
        <div>
          <label className="section-label mb-1 block">
            Default currency
          </label>
          <select
            value={currency}
            onChange={(e) => setCurrency(e.target.value)}
            className="field"
          >
            {CURRENCIES.map((c) => (
              <option key={c} value={c}>
                {c}
              </option>
            ))}
          </select>
        </div>

        <label className="flex items-center gap-2 text-sm text-[var(--color-paper-muted)]">
          <input
            type="checkbox"
            checked={runAutomationsOnImport}
            onChange={(e) => setRunAutomationsOnImport(e.target.checked)}
          />
          Run income automations on imported Money Manager income
        </label>

        {message === "Saved" && (
          <p className="text-sm" style={{ color: "var(--color-green)" }}>Saved</p>
        )}
        {message && message !== "Saved" && (
          <div className="rounded-lg px-3 py-2 text-sm" style={{ color: "var(--color-red)", background: "rgba(248,113,113,0.08)", border: "1px solid rgba(248,113,113,0.18)" }}>
            {message}
          </div>
        )}

        <button type="submit" disabled={saving} className="btn-primary">
          {saving ? <LoadingLabel>Saving…</LoadingLabel> : "Save"}
        </button>
      </form>

      <ChangePasswordForm />
    </div>
  );
}

/** Signs out every other device; this browser stays signed in. */
function ChangePasswordForm() {
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [confirm, setConfirm] = useState("");
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null);

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setMessage(null);
    if (next !== confirm) {
      setMessage({ ok: false, text: "The new passwords don't match" });
      return;
    }
    setSaving(true);
    try {
      await api.changePassword({ currentPassword: current, newPassword: next });
      setCurrent("");
      setNext("");
      setConfirm("");
      setMessage({ ok: true, text: "Password changed. Other devices have been signed out." });
    } catch (err) {
      setMessage({ ok: false, text: err instanceof Error ? err.message : "Couldn't change the password" });
    } finally {
      setSaving(false);
    }
  };

  return (
    <form
      onSubmit={onSubmit}
      className="panel mt-4 space-y-3 p-3"
      aria-busy={saving}
      inert={saving ? true : undefined}
    >
      <p className="section-label">Change password</p>
      <input
        type="password"
        placeholder="Current password"
        value={current}
        onChange={(e) => setCurrent(e.target.value)}
        className="field"
        autoComplete="current-password"
        required
      />
      <input
        type="password"
        placeholder="New password (8+ characters)"
        value={next}
        onChange={(e) => setNext(e.target.value)}
        className="field"
        autoComplete="new-password"
        minLength={8}
        required
      />
      <input
        type="password"
        placeholder="Confirm new password"
        value={confirm}
        onChange={(e) => setConfirm(e.target.value)}
        className="field"
        autoComplete="new-password"
        minLength={8}
        required
      />
      {message && (
        <p
          className="rounded-lg px-3 py-2 text-sm"
          style={
            message.ok
              ? { color: "var(--color-green)" }
              : {
                  color: "var(--color-red)",
                  background: "rgba(248,113,113,0.08)",
                  border: "1px solid rgba(248,113,113,0.18)",
                }
          }
        >
          {message.text}
        </p>
      )}
      <button type="submit" disabled={saving} className="btn-primary">
        {saving ? <LoadingLabel>Saving…</LoadingLabel> : "Change password"}
      </button>
    </form>
  );
}
