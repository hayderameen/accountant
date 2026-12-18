import { useState, type FormEvent } from "react";
import { Link, useLocation, useNavigate } from "react-router-dom";
import { api } from "../api/client";
import { useAuth } from "../hooks/useAuth";
import { LoadingLabel } from "../components/LoadingLabel";

/** Two steps: email → 6-digit code from the email + new password. Signs in on success. */
export function ForgotPasswordPage() {
  const { refreshUser } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [email, setEmail] = useState<string>(
    (location.state as { email?: string } | null)?.email ?? "",
  );
  const [codeSent, setCodeSent] = useState(false);
  const [code, setCode] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [error, setError] = useState("");
  const [info, setInfo] = useState("");
  const [loading, setLoading] = useState(false);

  const sendCode = async (e?: FormEvent) => {
    e?.preventDefault();
    setError("");
    setLoading(true);
    try {
      await api.forgotPassword(email.trim());
      setCodeSent(true);
      setInfo(`If ${email.trim()} has an account, a code is on its way. It expires in 10 minutes.`);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't send the code");
    } finally {
      setLoading(false);
    }
  };

  const reset = async (e: FormEvent) => {
    e.preventDefault();
    setError("");
    if (password !== confirm) {
      setError("The passwords don't match");
      return;
    }
    setLoading(true);
    try {
      await api.resetPassword({ email: email.trim(), code: code.trim(), password });
      await refreshUser();
      navigate("/");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't reset the password");
    } finally {
      setLoading(false);
    }
  };

  return (
    <div
      className="relative mx-auto flex min-h-dvh max-w-sm flex-col justify-center px-5"
      style={{ paddingTop: "2rem", paddingBottom: "3rem" }}
    >
      <div className="fade-up mb-7">
        <h1
          style={{
            fontSize: "1.85rem",
            fontWeight: 700,
            letterSpacing: "-0.04em",
            lineHeight: 1.1,
            color: "var(--color-paper)",
            marginBottom: "0.45rem",
          }}
        >
          Reset password
        </h1>
        <p style={{ fontSize: "0.9rem", color: "var(--color-mist)" }}>
          {codeSent
            ? "Enter the code from the email and choose a new password."
            : "We'll email you a 6-digit code."}
        </p>
      </div>

      {!codeSent ? (
        <form onSubmit={sendCode} className="fade-up space-y-3" aria-busy={loading} inert={loading ? true : undefined}>
          <input
            type="email"
            placeholder="Email address"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            className="field"
            autoComplete="email"
            required
          />
          {error && <ErrorText message={error} />}
          <button type="submit" className="btn-primary" disabled={loading}>
            {loading ? <LoadingLabel>Sending…</LoadingLabel> : "Send code"}
          </button>
        </form>
      ) : (
        <form onSubmit={reset} className="fade-up space-y-3" aria-busy={loading} inert={loading ? true : undefined}>
          {info && (
            <p className="text-sm" style={{ color: "var(--color-paper-muted)" }}>
              {info}
            </p>
          )}
          <input
            inputMode="numeric"
            autoComplete="one-time-code"
            placeholder="6-digit code"
            maxLength={6}
            value={code}
            onChange={(e) => setCode(e.target.value.replace(/\D/g, ""))}
            className="field"
            required
          />
          <input
            type="password"
            placeholder="New password (8+ characters)"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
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
          {error && <ErrorText message={error} />}
          <button type="submit" className="btn-primary" disabled={loading || code.length !== 6}>
            {loading ? <LoadingLabel>Saving…</LoadingLabel> : "Set new password"}
          </button>
          <button type="button" className="btn-ghost w-full" onClick={() => sendCode()} disabled={loading}>
            Send a new code
          </button>
        </form>
      )}

      <p className="mt-5 text-center text-sm" style={{ color: "var(--color-mist)" }}>
        <Link to="/login" style={{ color: "var(--color-sage-bright)", fontWeight: 500 }} className="hover:underline">
          Back to sign in
        </Link>
      </p>
    </div>
  );
}

function ErrorText({ message }: { message: string }) {
  return (
    <p
      className="rounded-lg px-3 py-2 text-sm"
      style={{
        color: "var(--color-red)",
        background: "rgba(248,113,113,0.08)",
        border: "1px solid rgba(248,113,113,0.18)",
      }}
    >
      {message}
    </p>
  );
}
