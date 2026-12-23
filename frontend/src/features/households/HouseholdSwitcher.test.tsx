import {
  QueryCache,
  QueryClient,
  QueryClientProvider,
  useQuery,
} from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactNode } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { HouseholdNotice } from "@/features/households/HouseholdNotice";
import { HouseholdSwitcher } from "@/features/households/HouseholdSwitcher";
import { text } from "@/features/households/text";
import { apiFetch } from "@/lib/api-client";
import { clearHouseholdNotice } from "@/lib/household-notice";
import { handleHouseholdError } from "@/lib/household-session";

const A = { id: "a", name: "Rivera household", role: "admin" };
const B = { id: "b", name: "Lake house", role: "member" };

const me = (current: typeof A, households = [A, B]) =>
  Response.json({
    id: "p1",
    displayName: "Sam",
    email: "sam@example.com",
    household: { id: current.id, name: current.name },
    role: current.role,
    households,
  });

const problem = (status: number, error: string) =>
  new Response(JSON.stringify({ status, error }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

type Call = { path: string; method: string; body: unknown };

function stubFetch(handler: (call: Call) => Response | Promise<Response>) {
  document.cookie = "XSRF-TOKEN=test-token";
  const calls: Call[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: string, init: RequestInit = {}) => {
      const call = {
        path: input,
        method: (init.method ?? "GET").toUpperCase(),
        body: typeof init.body === "string" ? JSON.parse(init.body) : null,
      };
      calls.push(call);
      return handler(call);
    }),
  );
  return calls;
}

afterEach(() => {
  vi.unstubAllGlobals();
  clearHouseholdNotice();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

describe("HouseholdSwitcher", () => {
  it("switchingResetsEveryQueryAndGoesHome", async () => {
    let current = A;
    // After the switch, `me` answers only when released, to see what shows in between.
    let releaseMe: (() => void) | undefined;
    const calls = stubFetch(({ path, method, body }) => {
      if (path === "/api/v1/me") {
        if (current === A) return me(A);
        return new Promise<Response>((resolve) => {
          releaseMe = () => resolve(me(B));
        });
      }
      if (path === "/api/v1/households/current" && method === "POST") {
        current = (body as { householdId: string }).householdId === "b" ? B : A;
        return new Response(null, { status: 204 });
      }
      throw new Error(`Unexpected fetch: ${method} ${path}`);
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    // Data from the household being left: nothing of it may survive the switch.
    queryClient.setQueryData(["accounts"], [{ id: "acct-in-a" }]);
    const router = createMemoryRouter(
      [
        { path: "/", element: <p>Home page</p> },
        { path: "/money", element: <HouseholdSwitcher variant="rail" /> },
      ],
      { initialEntries: ["/money"] },
    );
    render(
      <QueryClientProvider client={queryClient}>
        <RouterProvider router={router} />
      </QueryClientProvider>,
    );

    await userEvent.click(
      await screen.findByRole("button", {
        name: text.switcher.buttonLabel(A.name),
      }),
    );
    await userEvent.click(screen.getByRole("menuitemradio", { name: B.name }));

    expect(await screen.findByText("Home page")).toBeInTheDocument();
    expect(router.state.location.pathname).toBe("/");
    expect(
      calls.some(
        (c) =>
          c.path === "/api/v1/households/current" &&
          (c.body as { householdId: string }).householdId === "b",
      ),
    ).toBe(true);
    expect(queryClient.getQueryData(["accounts"])).toBeUndefined();
    // Until B's `me` arrives, nothing of A's (name, role) is left to render.
    expect(queryClient.getQueryData(["me"])).toBeUndefined();
    await waitFor(() => expect(releaseMe).toBeDefined());
    releaseMe?.();
    await waitFor(() =>
      expect(
        queryClient.getQueryData<{ household: { id: string } }>(["me"])
          ?.household.id,
      ).toBe("b"),
    );
  });

  it("switcherHiddenWithOneHousehold", async () => {
    const calls = stubFetch(({ path }) => {
      if (path === "/api/v1/me") return me(A, [A]);
      throw new Error(`Unexpected fetch: ${path}`);
    });
    const router = createMemoryRouter(
      [{ path: "/", element: <HouseholdSwitcher variant="rail" /> }],
      { initialEntries: ["/"] },
    );
    const { container } = render(
      <QueryClientProvider
        client={
          new QueryClient({ defaultOptions: { queries: { retry: false } } })
        }
      >
        <RouterProvider router={router} />
      </QueryClientProvider>,
    );
    await waitFor(() =>
      expect(calls.some((c) => c.path === "/api/v1/me")).toBe(true),
    );
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    expect(container).toBeEmptyDOMElement();
  });

  it("switcherShownWithTwo", async () => {
    stubFetch(({ path }) => {
      if (path === "/api/v1/me") return me(A);
      throw new Error(`Unexpected fetch: ${path}`);
    });
    const router = createMemoryRouter(
      [{ path: "/", element: <HouseholdSwitcher variant="rail" /> }],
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
    expect(
      await screen.findByRole("button", {
        name: text.switcher.buttonLabel(A.name),
      }),
    ).toBeInTheDocument();
  });

  it("listsEveryHouseholdWithTheCurrentOneCheckedAndNewHousehold", async () => {
    stubFetch(({ path }) => {
      if (path === "/api/v1/me") return me(A);
      throw new Error(`Unexpected fetch: ${path}`);
    });
    const router = createMemoryRouter(
      [{ path: "/", element: <HouseholdSwitcher variant="menu" /> }],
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

    await userEvent.click(
      await screen.findByRole("button", {
        name: text.switcher.buttonLabel(A.name),
      }),
    );

    expect(screen.getByRole("menuitemradio", { name: A.name })).toHaveAttribute(
      "aria-checked",
      "true",
    );
    expect(screen.getByRole("menuitemradio", { name: B.name })).toHaveAttribute(
      "aria-checked",
      "false",
    );
    expect(
      screen.getByRole("menuitem", { name: text.switcher.newHousehold }),
    ).toBeInTheDocument();
  });

  it("accessEndedLandsOnTheNextHouseholdWithANotice", async () => {
    // The person was removed from A while this tab was open; the server moved the session to B.
    let removed = false;
    stubFetch(({ path }) => {
      if (path === "/api/v1/me") return me(removed ? B : A);
      if (path === "/api/v1/accounts") {
        // Like the server: the first request after the removal is refused, the rest work in B.
        if (removed) return Response.json([]);
        removed = true;
        return problem(403, "household_access_ended");
      }
      throw new Error(`Unexpected fetch: ${path}`);
    });
    let router: ReturnType<typeof createMemoryRouter> | undefined;
    const queryClient: QueryClient = new QueryClient({
      queryCache: new QueryCache({
        onError: (error) =>
          handleHouseholdError(
            queryClient,
            error,
            (to) => void router?.navigate(to, { replace: true }),
          ),
      }),
      defaultOptions: { queries: { retry: false } },
    });

    function MePage({ children }: { children: ReactNode }) {
      const meQuery = useQuery({
        queryKey: ["me"],
        queryFn: () => apiFetch("/api/v1/me"),
      });
      return meQuery.isSuccess ? children : null;
    }
    function AccountsPage() {
      useQuery({
        queryKey: ["accounts"],
        queryFn: () => apiFetch("/api/v1/accounts"),
      });
      return <p>Accounts page</p>;
    }
    router = createMemoryRouter(
      [
        {
          path: "/",
          element: (
            <MePage>
              <HouseholdNotice />
              <p>Home page</p>
            </MePage>
          ),
        },
        {
          path: "/money",
          element: (
            <MePage>
              <AccountsPage />
            </MePage>
          ),
        },
      ],
      { initialEntries: ["/money"] },
    );
    render(
      <QueryClientProvider client={queryClient}>
        <RouterProvider router={router} />
      </QueryClientProvider>,
    );

    expect(await screen.findByText("Home page")).toBeInTheDocument();
    expect(router.state.location.pathname).toBe("/");
    expect(
      await screen.findByText(text.notice.accessEnded(A.name, B.name)),
    ).toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent(A.name);
  });

  it("accessEndedNeverShowsTheLostHouseholdAsCurrent", async () => {
    let removed = false;
    let releaseMe: (() => void) | undefined;
    stubFetch(({ path }) => {
      if (path === "/api/v1/me") {
        if (!removed) return me(A);
        return new Promise<Response>((resolve) => {
          releaseMe = () => resolve(me(B));
        });
      }
      if (path === "/api/v1/accounts") {
        if (removed) return Response.json([]);
        removed = true;
        return problem(403, "household_access_ended");
      }
      throw new Error(`Unexpected fetch: ${path}`);
    });
    let router: ReturnType<typeof createMemoryRouter> | undefined;
    const queryClient: QueryClient = new QueryClient({
      queryCache: new QueryCache({
        onError: (error) =>
          handleHouseholdError(
            queryClient,
            error,
            (to) => void router?.navigate(to, { replace: true }),
          ),
      }),
      defaultOptions: { queries: { retry: false } },
    });
    function Page() {
      useQuery({
        queryKey: ["accounts"],
        queryFn: () => apiFetch("/api/v1/accounts"),
      });
      return <p>Accounts page</p>;
    }
    // The notice renders whatever `me` holds, as it does in the shell, with no gate around it.
    router = createMemoryRouter(
      [
        {
          path: "/",
          element: (
            <>
              <HouseholdNotice />
              <p>Home page</p>
            </>
          ),
        },
        { path: "/money", element: <Page /> },
      ],
      { initialEntries: ["/money"] },
    );
    await queryClient.fetchQuery({
      queryKey: ["me"],
      queryFn: () => apiFetch("/api/v1/me"),
    });
    render(
      <QueryClientProvider client={queryClient}>
        <RouterProvider router={router} />
      </QueryClientProvider>,
    );

    expect(await screen.findByText("Home page")).toBeInTheDocument();
    await waitFor(() => expect(releaseMe).toBeDefined());
    // Pending refetch: the lost household is never named as the current one.
    expect(
      screen.queryByText(text.notice.accessEnded(A.name, A.name)),
    ).not.toBeInTheDocument();
    expect(queryClient.getQueryData(["me"])).toBeUndefined();

    releaseMe?.();
    expect(
      await screen.findByText(text.notice.accessEnded(A.name, B.name)),
    ).toBeInTheDocument();
  });
});
