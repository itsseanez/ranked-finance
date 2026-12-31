import { createBrowserRouter, type RouteObject } from "react-router";
import { AccountsRedirect } from "@/app/pages/AccountsRedirect";
import { SettingsAccountsPage } from "@/app/pages/SettingsAccountsPage";
import { SettingsIndex } from "@/app/pages/SettingsIndex";
import { SettingsInstitutionsPage } from "@/app/pages/SettingsInstitutionsPage";
import { SettingsTagsPage } from "@/app/pages/SettingsTagsPage";
import { SettingsLayout } from "@/app/pages/SettingsLayout";
import { AppShell } from "@/app/shell/AppShell";
import { AccountDetailPage } from "@/features/accounts/AccountDetailPage";
import { LoginPage } from "@/features/auth/LoginPage";
import { RequireAuth } from "@/features/auth/RequireAuth";
import { PlaidOAuthPage } from "@/features/connections/PlaidOAuthPage";
import { HomePage } from "@/features/home/HomePage";
import { HouseholdSettingsPage } from "@/features/households/HouseholdSettingsPage";
import { InvitePage } from "@/features/households/InvitePage";
import { ProfileSettingsPage } from "@/features/households/ProfileSettingsPage";
import { RequireHousehold } from "@/features/households/RequireHousehold";
import { MoneyPage } from "@/features/money/MoneyPage";
import { NotificationsPage } from "@/features/notifications/NotificationsPage";
import { IncomeSettingsPage } from "@/features/plan/IncomeSettingsPage";
import { PlanPage } from "@/features/plan/PlanPage";
import { RanksPage } from "@/features/ranks/RanksPage";
import { MonthlyRecapPage } from "@/features/reports/MonthlyRecapPage";
import { RecapsListPage } from "@/features/reports/RecapsListPage";
import { ReportsPage } from "@/features/reports/ReportsPage";
import { TagReportPage } from "@/features/reports/TagReportPage";
import { YearlyRecapPage } from "@/features/reports/YearlyRecapPage";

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
    { path: "income", element: <IncomeSettingsPage /> },
    { path: "tags", element: <SettingsTagsPage /> },
    { path: "household", element: <HouseholdSettingsPage /> },
    { path: "profile", element: <ProfileSettingsPage /> },
  ],
};

export const routes: RouteObject[] = [
  { path: "login", element: <LoginPage /> },
  // An invite link (`/invite#<token>`): works signed out, signed in, or with no household.
  { path: "invite", element: <InvitePage /> },
  {
    element: (
      <RequireAuth>
        <RequireHousehold>
          <AppShell />
        </RequireHousehold>
      </RequireAuth>
    ),
    children: [
      { index: true, element: <HomePage /> },
      { path: "accounts/:id", element: <AccountDetailPage /> },
      { path: "plan", element: <PlanPage /> },
      { path: "reports", element: <ReportsPage /> },
      { path: "reports/tags/:id", element: <TagReportPage /> },
      { path: "reports/recaps", element: <RecapsListPage /> },
      { path: "reports/recaps/monthly/:month", element: <MonthlyRecapPage /> },
      { path: "reports/recaps/yearly/:year", element: <YearlyRecapPage /> },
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
