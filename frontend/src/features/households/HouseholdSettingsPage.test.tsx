import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { HouseholdSettingsPage } from "@/features/households/HouseholdSettingsPage";
import { text } from "@/features/households/text";

afterEach(() => vi.unstubAllGlobals());

describe("HouseholdSettingsPage", () => {
  it("settingsOffersNewHousehold", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: string) => {
        if (input === "/api/v1/me") {
          return Response.json({
            id: "p1",
            displayName: "Sam",
            email: "sam@example.com",
            household: { id: "a", name: "Rivera household" },
            role: "guest",
            households: [{ id: "a", name: "Rivera household", role: "guest" }],
          });
        }
        if (input === "/api/v1/households/current") {
          return Response.json({
            id: "a",
            name: "Rivera household",
            timeZone: "America/New_York",
            homeCurrency: "USD",
            people: [
              { id: "p1", displayName: "Sam", role: "guest", you: true },
            ],
          });
        }
        throw new Error(`Unexpected fetch: ${input}`);
      }),
    );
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

    await userEvent.click(
      await screen.findByRole("button", { name: text.switcher.newHousehold }),
    );

    expect(
      await screen.findByRole("dialog", { name: text.newHousehold.title }),
    ).toBeInTheDocument();
  });
});
