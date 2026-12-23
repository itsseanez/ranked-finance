import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { HouseholdSettingsPage } from "@/features/households/HouseholdSettingsPage";
import { text } from "@/features/households/text";

const t = text.settings;

type Role = "admin" | "member" | "guest";
type Call = { path: string; method: string };

const meAs = (role: Role) =>
  Response.json({
    id: "p1",
    displayName: "Sam",
    email: "sam@example.com",
    household: { id: "a", name: "Rivera household" },
    role,
    households: [{ id: "a", name: "Rivera household", role }],
  });

const householdWith = (role: Role) =>
  Response.json({
    id: "a",
    name: "Rivera household",
    timeZone: "America/New_York",
    homeCurrency: "USD",
    people: [
      { id: "p1", displayName: "Sam", role, you: true, hasPhoto: false },
      { id: "p2", displayName: "Alex Rivera", role: "admin", hasPhoto: false },
    ],
  });

const invite = {
  id: "i1",
  name: "Jo",
  role: "member",
  createdAt: "2026-12-22T15:00:00Z",
  expiresAt: "2026-12-25T15:00:00Z",
};

/** Answers the page's requests; `extra` handles anything else (writes, the invite list). */
function stubFetch(
  role: Role,
  extra: (call: Call) => Response | undefined = () => undefined,
) {
  document.cookie = "XSRF-TOKEN=test-token";
  const calls: Call[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: string, init: RequestInit = {}) => {
      const call = {
        path: input,
        method: (init.method ?? "GET").toUpperCase(),
      };
      calls.push(call);
      const answer = extra(call);
      if (answer) return answer;
      if (call.path === "/api/v1/me") return meAs(role);
      if (call.path === "/api/v1/household") return householdWith(role);
      throw new Error(`Unexpected fetch: ${call.method} ${call.path}`);
    }),
  );
  return calls;
}

function renderPage() {
  const router = createMemoryRouter(
    [{ path: "/", element: <HouseholdSettingsPage /> }],
    { initialEntries: ["/"] },
  );
  render(
    <QueryClientProvider
      client={
        new QueryClient({ defaultOptions: { queries: { retry: false } } })
      }
    >
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
}

afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

describe("HouseholdSettingsPage", () => {
  it("settingsOffersNewHousehold", async () => {
    stubFetch("guest");
    renderPage();

    await userEvent.click(
      await screen.findByRole("button", { name: text.switcher.newHousehold }),
    );

    expect(
      await screen.findByRole("dialog", { name: text.newHousehold.title }),
    ).toBeInTheDocument();
  });

  it("copyLinkIssuesAFreshLinkAndSaysTheOldOneStops", async () => {
    const user = userEvent.setup();
    const calls = stubFetch("admin", ({ path, method }) => {
      if (path === "/api/v1/household/invites" && method === "GET") {
        return Response.json([invite]);
      }
      if (path === "/api/v1/household/invites/i1/link" && method === "POST") {
        return Response.json({
          url: "http://localhost:5173/invite#token=fresh",
        });
      }
      return undefined;
    });
    renderPage();

    const row = (await screen.findByText("Jo")).closest("li")!;
    expect(within(row).getByText(t.pending)).toBeInTheDocument();
    // The warning is on screen before the click, not only after it.
    expect(screen.getByText(t.copyLinkHint)).toBeVisible();
    // The live region is there before anything goes in it, so screen readers announce it.
    const status = within(row).getByRole("status");
    expect(status).toBeEmptyDOMElement();
    await user.click(
      within(row).getByRole("button", { name: t.copyLinkLabel("Jo") }),
    );

    await waitFor(() => expect(status).toHaveTextContent(t.copiedOldStops));
    expect(within(row).getByRole("status")).toBe(status);
    expect(await navigator.clipboard.readText()).toBe(
      "http://localhost:5173/invite#token=fresh",
    );
    expect(calls).toContainEqual({
      path: "/api/v1/household/invites/i1/link",
      method: "POST",
    });
  });

  it("revokeAsksNothingAndRemovesTheRow", async () => {
    let invites = [invite];
    const calls = stubFetch("admin", ({ path, method }) => {
      if (path === "/api/v1/household/invites" && method === "GET") {
        return Response.json(invites);
      }
      if (path === "/api/v1/household/invites/i1" && method === "DELETE") {
        invites = [];
        return new Response(null, { status: 204 });
      }
      return undefined;
    });
    renderPage();

    await userEvent.click(
      await screen.findByRole("button", { name: t.revokeLabel("Jo") }),
    );

    await waitFor(() => expect(screen.queryByText("Jo")).toBeNull());
    expect(screen.queryByRole("dialog")).toBeNull();
    // Focus lands somewhere useful, not on the page body.
    expect(
      screen.getByRole("button", { name: text.inviteDialog.open }),
    ).toHaveFocus();
    expect(calls).toContainEqual({
      path: "/api/v1/household/invites/i1",
      method: "DELETE",
    });
  });

  it("unnamedInviteSaysItsRoleOnce", async () => {
    stubFetch("admin", ({ path, method }) => {
      if (path === "/api/v1/household/invites" && method === "GET") {
        return Response.json([{ ...invite, name: undefined, role: "guest" }]);
      }
      return undefined;
    });
    renderPage();

    const row = (await screen.findByText(t.invitedAs.guest)).closest("li")!;
    expect(within(row).queryByText(/^Guest/)).toBeNull();
    expect(within(row).getByText(/^Expires /)).toBeInTheDocument();
  });

  it("membersSeeNoInviteControls", async () => {
    const calls = stubFetch("member");
    renderPage();

    expect(await screen.findByText("Alex Rivera")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: text.inviteDialog.open }),
    ).toBeNull();
    expect(screen.queryByRole("button", { name: /revoke/i })).toBeNull();
    expect(screen.queryByRole("button", { name: /copy link/i })).toBeNull();
    expect(screen.queryByRole("button", { name: /remove/i })).toBeNull();
    expect(
      calls.some((c) => c.path.startsWith("/api/v1/household/invites")),
    ).toBe(false);
  });
});
