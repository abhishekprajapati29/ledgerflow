import { NavLink, Outlet, useNavigate } from "react-router";
import { useAuth } from "../features/auth/AuthContext";
import { useLiveConnected } from "../features/accounts/LiveUpdates";

export function Layout() {
  const { session, logout } = useAuth();
  const live = useLiveConnected();
  const navigate = useNavigate();
  const isOperator = session?.role === "OPERATOR";

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <img src="/favicon.svg" alt="" width={26} height={26} />
          <span>LedgerFlow</span>
        </div>
        <nav>
          {!isOperator && <NavLink to="/" end>Accounts</NavLink>}
          {!isOperator && <NavLink to="/webhooks">Webhooks</NavLink>}
          {isOperator && <NavLink to="/ops" end>Operations</NavLink>}
        </nav>
        <div className="user">
          <span className={`live-dot ${live ? "on" : ""}`} title={live ? "Live updates connected" : "Reconnecting"} />
          <span className="muted">{session?.username}{isOperator ? " · operator" : ""}</span>
          <button className="button ghost" onClick={async () => { await logout(); navigate("/login"); }}>
            Sign out
          </button>
        </div>
      </header>
      <main className="content">
        <Outlet />
      </main>
    </div>
  );
}
