import { createBrowserRouter, type RouteObject } from "react-router";
import { AccountsPage } from "@/app/pages/AccountsPage";
import { SettingsRoute } from "@/app/pages/SettingsRoute";
import { AppShell } from "@/app/shell/AppShell";
import { AccountDetailPage } from "@/features/accounts/AccountDetailPage";
import { LoginPage } from "@/features/auth/LoginPage";
import { RequireAuth } from "@/features/auth/RequireAuth";
import { PlaidOAuthPage } from "@/features/connections/PlaidOAuthPage";
import { HomePage } from "@/features/home/HomePage";
import { MoneyPage } from "@/features/money/MoneyPage";
import { NotificationsPage } from "@/features/notifications/NotificationsPage";
import { PlanPage } from "@/features/plan/PlanPage";
import { RanksPage } from "@/features/ranks/RanksPage";

export const routes: RouteObject[] = [
  { path: "login", element: <LoginPage /> },
  {
    element: (
      <RequireAuth>
        <AppShell />
      </RequireAuth>
    ),
    children: [
      { index: true, element: <HomePage /> },
      { path: "accounts/:id", element: <AccountDetailPage /> },
      { path: "plan", element: <PlanPage /> },
      { path: "money", element: <MoneyPage /> },
      { path: "ranks", element: <RanksPage /> },
      { path: "accounts", element: <AccountsPage /> },
      { path: "settings", element: <SettingsRoute /> },
      { path: "notifications", element: <NotificationsPage /> },
      // An OAuth bank returns here (PLAID_REDIRECT_URI) to finish linking.
      { path: "plaid/oauth", element: <PlaidOAuthPage /> },
    ],
  },
];

export const router = createBrowserRouter(routes);
