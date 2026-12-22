import { createBrowserRouter, type RouteObject } from "react-router";
import { AccountsRedirect } from "@/app/pages/AccountsRedirect";
import { SettingsAccountsPage } from "@/app/pages/SettingsAccountsPage";
import { SettingsIndex } from "@/app/pages/SettingsIndex";
import { SettingsInstitutionsPage } from "@/app/pages/SettingsInstitutionsPage";
import { SettingsLayout } from "@/app/pages/SettingsLayout";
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
import { ReportsPage } from "@/features/reports/ReportsPage";

/** The old Accounts page's address: every link to it forwards to where that thing lives now. */
export const accountsRoute: RouteObject = {
  path: "accounts",
  element: <AccountsRedirect />,
};

/** Settings: its section list in the side panel, and one child route per section. */
export const settingsRoute: RouteObject = {
  path: "settings",
  element: <SettingsLayout />,
  children: [
    { index: true, element: <SettingsIndex /> },
    { path: "accounts", element: <SettingsAccountsPage /> },
    { path: "institutions", element: <SettingsInstitutionsPage /> },
  ],
};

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
      { path: "reports", element: <ReportsPage /> },
      { path: "money", element: <MoneyPage /> },
      { path: "ranks", element: <RanksPage /> },
      accountsRoute,
      settingsRoute,
      { path: "notifications", element: <NotificationsPage /> },
      // An OAuth bank returns here (PLAID_REDIRECT_URI) to finish linking.
      { path: "plaid/oauth", element: <PlaidOAuthPage /> },
    ],
  },
];

export const router = createBrowserRouter(routes);
