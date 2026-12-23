import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { LeaveDialog } from "@/features/households/LeaveDialog";
import { text } from "@/features/households/text";

afterEach(() => vi.unstubAllGlobals());

/** Opens the dialog for a person with this role and these accounts, in their only household. */
function renderLeave(role: string, accounts: object[]) {
  const fetched = vi.fn(async (input: string) => {
    if (input === "/api/v1/me") {
      return Response.json({
        id: "p1",
        displayName: "Sam",
        email: "sam@example.com",
        household: { id: "a", name: "Rivera household" },
        role,
        households: [{ id: "a", name: "Rivera household", role }],
      });
    }
    if (input === "/api/v1/accounts") {
      return Response.json(accounts);
    }
    throw new Error(`Unexpected fetch: ${input}`);
  });
  vi.stubGlobal("fetch", fetched);
  const router = createMemoryRouter(
    [
      {
        path: "/",
        element: (
          <LeaveDialog householdName="Rivera household" onClose={() => {}} />
        ),
      },
    ],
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
  return fetched;
}

const mine = (visibility: string) => ({
  id: crypto.randomUUID(),
  name: "Stash",
  visibility,
  ownedByYou: true,
});

describe("LeaveDialog", () => {
  it("says where your private accounts go when you own some, even as a guest", async () => {
    const fetched = renderLeave("guest", [mine("private")]);
    await vi.waitFor(() => expect(fetched).toHaveBeenCalledTimes(2));
    await new Promise((r) => setTimeout(r, 50));
    expect(screen.getByText(text.leave.privateNote)).toBeInTheDocument();
  });

  it("says nothing about private accounts when you own none", async () => {
    const fetched = renderLeave("member", [
      mine("shared"),
      { ...mine("private"), ownedByYou: false },
    ]);
    expect(
      await screen.findByRole("dialog", {
        name: text.leave.title("Rivera household"),
      }),
    ).toBeInTheDocument();
    await vi.waitFor(() => expect(fetched).toHaveBeenCalledTimes(2));
    await new Promise((r) => setTimeout(r, 50));
    expect(screen.queryByText(text.leave.privateNote)).not.toBeInTheDocument();
  });
});
