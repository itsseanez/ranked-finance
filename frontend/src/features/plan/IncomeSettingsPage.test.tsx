import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { IncomeSettingsPage } from "@/features/plan/IncomeSettingsPage";
import type { IncomeSources } from "@/lib/plan";
import { wholeText } from "@/test/whole-text";

const SOURCES = "/api/v1/plan/income-sources";

const data: IncomeSources = {
  currency: "USD",
  steadyMonthly: "11600.00",
  sources: [
    {
      id: "s1",
      name: "Acme Corp",
      type: "salary",
      schedule: "biweekly",
      plannedAmount: "4600.00",
      monthlyAmount: "9200.00",
      accountId: "a1",
      accountName: "Checking",
      earnerUserId: "u1",
      earnerName: "Alex Rivera",
      active: true,
    },
    {
      id: "s2",
      name: "Corner Bar",
      type: "tips",
      schedule: "weekly",
      plannedAmount: "600.00",
      monthlyAmount: "2400.00",
      shiftPay: "120.00",
      shiftPayEstimated: true,
      active: true,
    },
    {
      id: "s3",
      name: "Rideshare",
      type: "gig",
      schedule: "irregular",
      plannedAmount: "300.00",
      monthlyAmount: "300.00",
      shiftPay: "90.00",
      shiftPayEstimated: false,
      active: false,
    },
  ],
  proposals: [
    {
      matchKey: "a1:MERCY HOSPITAL",
      merchantKey: "MERCY HOSPITAL",
      suggestedName: "Mercy Hospital",
      accountId: "a1",
      accountName: "Checking",
      type: "hourly",
      schedule: "biweekly",
      suggestedPlannedAmount: "1800.00",
      averageAmount: "2050.00",
      rangeLow: "1500.00",
      rangeHigh: "2600.00",
      depositCount: 8,
      lastDepositDate: "2026-12-18",
    },
  ],
};

function renderPage(role = "member", response: IncomeSources = data) {
  const sent: { method: string; path: string; body?: unknown }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      if (method !== "GET") {
        const body = init?.body ? JSON.parse(String(init.body)) : undefined;
        sent.push({ method, path, body });
        return new Response(null, { status: 204 });
      }
      if (path === "/api/v1/me") return Response.json({ id: "u1", role });
      if (path === SOURCES) return Response.json(response);
      if (path === "/api/v1/household")
        return Response.json({
          people: [{ id: "u1", displayName: "Alex Rivera" }],
        });
      if (path === "/api/v1/accounts")
        return Response.json([{ id: "a1", name: "Checking", kind: "cash" }]);
      throw new Error(`Unexpected fetch: ${method} ${path}`);
    }),
  );
  render(
    <MemoryRouter>
      <QueryClientProvider
        client={
          new QueryClient({ defaultOptions: { queries: { retry: false } } })
        }
      >
        <IncomeSettingsPage />
      </QueryClientProvider>
    </MemoryRouter>,
  );
  return sent;
}

const choose = async (source: string, action: string) => {
  await userEvent.click(
    await screen.findByRole("button", { name: `More for ${source}` }),
  );
  await userEvent.click(screen.getByRole("menuitem", { name: action }));
};

beforeEach(() => {
  document.cookie = "XSRF-TOKEN=test-token";
});
afterEach(() => vi.unstubAllGlobals());

describe("IncomeSettingsPage", () => {
  it("showsTheTotalTheSuggestionsAndEverySource", async () => {
    renderPage();
    const summary = within(
      await screen.findByRole("region", { name: "Steady pay" }),
    );
    expect(summary.getByText("$11,600")).toBeInTheDocument();
    expect(
      summary.getByText("2 active sources · 1 paused"),
    ).toBeInTheDocument();
    // Fixed and variable are split by name and amount, without the paused source.
    expect(summary.getByText("$9,200")).toBeInTheDocument();
    expect(summary.getByText("$2,400")).toBeInTheDocument();

    const found = within(
      await screen.findByRole("region", {
        name: "Detected from your deposits",
      }),
    );
    expect(
      found.getByText("8 deposits · Last on Dec 18, 2026"),
    ).toBeInTheDocument();
    for (const [label, amount] of [
      ["Low", "$1,500"],
      ["Steady", "$1,800"],
      ["Average", "$2,050"],
      ["High", "$2,600"],
    ])
      expect(found.getByText(label).nextElementSibling).toHaveTextContent(
        amount,
      );

    const list = within(screen.getByRole("region", { name: "Income sources" }));
    expect(list.getByText("$4,600 every 2 weeks")).toBeInTheDocument();
    expect(list.getByText("~$120/shift est.")).toBeInTheDocument();
    expect(list.getByText("$90/session")).toBeInTheDocument();
    expect(list.getByText("Paused")).toBeInTheDocument();
    expect(list.getByRole("link", { name: "Checking" })).toHaveAttribute(
      "href",
      "/accounts/a1",
    );
  });

  it("reviewOpensTheDialogFilledIn", async () => {
    renderPage();
    await userEvent.click(
      await screen.findByRole("button", {
        name: "Review & confirm Mercy Hospital",
      }),
    );
    const dialog = within(
      screen.getByRole("dialog", { name: "Confirm income source" }),
    );
    expect(dialog.getByLabelText("Name")).toHaveValue("Mercy Hospital");
    expect(dialog.getByRole("radio", { name: "Hourly" })).toBeChecked();
    expect(dialog.getByRole("radio", { name: "Every 2 weeks" })).toBeChecked();
    expect(dialog.getByLabelText("Pay per paycheck")).toHaveValue("1,800");
    expect(dialog.getByLabelText("Typical low")).toHaveValue("1,500");
    expect(dialog.getByLabelText("Typical high")).toHaveValue("2,600");
    expect(dialog.getByLabelText(/Deposited to/)).toHaveValue("a1");
  });

  it("dismissSendsTheMatchKey", async () => {
    const sent = renderPage();
    await userEvent.click(
      await screen.findByRole("button", { name: "Dismiss Mercy Hospital" }),
    );
    await vi.waitFor(() =>
      expect(sent).toEqual([
        {
          method: "POST",
          path: `${SOURCES}/proposals/dismiss`,
          body: { matchKey: "a1:MERCY HOSPITAL" },
        },
      ]),
    );
  });

  it("pauseResumeAndDeleteAreInTheMenu", async () => {
    const sent = renderPage();
    await choose("Acme Corp", "Pause");
    await vi.waitFor(() =>
      expect(sent[0]).toEqual({
        method: "PATCH",
        path: `${SOURCES}/s1`,
        body: { active: false },
      }),
    );
    await choose("Rideshare", "Resume");
    await vi.waitFor(() =>
      expect(sent[1]).toMatchObject({
        path: `${SOURCES}/s3`,
        body: { active: true },
      }),
    );

    await choose("Corner Bar", "Delete");
    const confirm = screen.getByRole("button", { name: "Delete source" });
    expect(confirm).toHaveFocus();
    expect(screen.getByText(wholeText("Enter to delete"))).toBeInTheDocument();
    await userEvent.click(confirm);
    await vi.waitFor(() =>
      expect(sent[2]).toMatchObject({
        method: "DELETE",
        path: `${SOURCES}/s2`,
      }),
    );
  });

  it("guestsOnlyLook", async () => {
    renderPage("guest");
    expect(await screen.findByText("Acme Corp")).toBeInTheDocument();
    expect(screen.queryByText("Mercy Hospital")).not.toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("withNothingYetItInvitesTheFirstSourceUnlessYouAreAGuest", async () => {
    const empty = {
      currency: "USD",
      steadyMonthly: "0.00",
      sources: [],
      proposals: [],
    };
    renderPage("member", empty);
    expect(
      await screen.findByText("Tell your plan how you get paid"),
    ).toBeInTheDocument();
    expect(
      screen.getAllByRole("button", { name: "Add income source" }),
    ).not.toHaveLength(0);
  });
});
