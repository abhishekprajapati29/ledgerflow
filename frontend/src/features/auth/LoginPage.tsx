import { useState, type FormEvent } from "react";
import { Link, Navigate, useLocation, useNavigate } from "react-router";
import { useAuth } from "./AuthContext";
import { ErrorMessage } from "../../components/ui";

export function LoginPage({ mode }: { mode: "login" | "register" }) {
  const { session, login, register } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  if (session) return <Navigate to={session.role === "OPERATOR" ? "/ops" : "/"} replace />;

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await (mode === "login" ? login : register)(username.trim().toLowerCase(), password);
      navigate((location.state as { from?: string } | null)?.from ?? "/", { replace: true });
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="auth-page">
      <form className="auth-card" onSubmit={submit}>
        <div className="brand large">
          <img src="/favicon.svg" alt="" width={36} height={36} />
          <span>LedgerFlow</span>
        </div>
        <h1>{mode === "login" ? "Sign in" : "Create your account"}</h1>
        <label>
          Username
          <input value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" required
                 minLength={3} maxLength={32} pattern="[a-zA-Z0-9._\-]+" />
        </label>
        <label>
          Password
          <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required
                 autoComplete={mode === "login" ? "current-password" : "new-password"}
                 minLength={mode === "register" ? 10 : 1} />
          {mode === "register" && <small className="muted">At least 10 characters.</small>}
        </label>
        <ErrorMessage error={error} />
        <button className="button primary" disabled={busy}>{busy ? "Please wait…" : mode === "login" ? "Sign in" : "Create account"}</button>
        <p className="muted center">
          {mode === "login" ? <>New here? <Link to="/register">Create an account</Link></> : <>Have an account? <Link to="/login">Sign in</Link></>}
        </p>
      </form>
    </div>
  );
}
