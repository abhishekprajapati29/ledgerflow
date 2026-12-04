import { Navigate, Outlet, RouterProvider, createBrowserRouter, useLocation } from "react-router";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { AuthProvider, useAuth } from "./features/auth/AuthContext";
import { LoginPage } from "./features/auth/LoginPage";
import { Layout } from "./components/Layout";
import { ToastProvider } from "./components/Toasts";
import { LiveUpdatesProvider } from "./features/accounts/LiveUpdates";
import { AccountsPage } from "./features/accounts/AccountsPage";
import { AccountPage } from "./features/accounts/AccountPage";
import { WebhooksPage } from "./features/webhooks/WebhooksPage";
import { OpsPage } from "./features/ops/OpsPage";
import { ApiError } from "./lib/api";

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 10_000,
      // Do not retry client errors (404, 403...): they will not fix themselves.
      retry: (count, error) => !(error instanceof ApiError && error.status < 500) && count < 2,
    },
  },
});

function RequireAuth({ role }: { role?: "OPERATOR" | "CUSTOMER" }) {
  const { status, session } = useAuth();
  const location = useLocation();
  if (status === "loading") return <div className="splash">Loading…</div>;
  if (!session) return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  if (role && session.role !== role) return <Navigate to={session.role === "OPERATOR" ? "/ops" : "/"} replace />;
  return <Outlet />;
}

const router = createBrowserRouter([
  { path: "/login", element: <LoginPage mode="login" /> },
  { path: "/register", element: <LoginPage mode="register" /> },
  {
    element: <RequireAuth />,
    children: [{
      element: <LiveUpdatesProvider><Layout /></LiveUpdatesProvider>,
      children: [
        {
          element: <RequireAuth role="CUSTOMER" />,
          children: [
            { path: "/", element: <AccountsPage /> },
            { path: "/accounts/:id", element: <AccountPage /> },
            { path: "/webhooks", element: <WebhooksPage /> },
          ],
        },
        { element: <RequireAuth role="OPERATOR" />, children: [{ path: "/ops", element: <OpsPage /> }] },
      ],
    }],
  },
  { path: "*", element: <Navigate to="/" replace /> },
]);

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <AuthProvider>
          <RouterProvider router={router} />
        </AuthProvider>
      </ToastProvider>
    </QueryClientProvider>
  );
}
