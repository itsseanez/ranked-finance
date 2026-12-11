import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { useState } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TransactionCategory } from "@/features/accounts/TransactionCategory";
import type { CategoryGroup, TransactionRow } from "@/lib/categories";

type Call = { method: string; path: string; body: unknown };
let calls: Call[] = [];

/** Answers each PATCH with the next status in `statuses` (200 when they run out). */
function stubFetch(statuses: (number | Promise<number>)[] = []) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
      const path = typeof input === "string" ? input : String(input);
      const method = (init.method ?? "GET").toUpperCase();
      const body =
        typeof init.body === "string" ? JSON.parse(init.body) : undefined;
      calls.push({ method, path, body });
      if (method !== "PATCH")
        throw new Error(`Unexpected fetch: ${method} ${path}`);
      const status = await (statuses.shift() ?? 200);
      if (status !== 200) {
        return new Response(JSON.stringify({ status, error: "conflict" }), {
          status,
          headers: { "Content-Type": "application/problem+json" },
        });
      }
      return new Response(JSON.stringify({ id: path.split("/")[4] }), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    }),
  );
}

const categories: CategoryGroup[] = [
  {
    key: "transfer",
    name: "Transfers",
    categories: [
      { key: "transfer.card_payment", name: "Credit card payment" },
      { key: "transfer.between_accounts", name: "Between your accounts" },
    ],
  },
  {
    key: "debt",
    name: "Debt payments",
    categories: [
      { key: "debt.personal_loan", name: "Personal loan" },
      { key: "debt.auto_loan", name: "Auto loan" },
    ],
  },
];

const row = (id: string, merchant: string, merchantKey = merchant) =>
  ({
    id,
    merchant,
    merchantKey,
    description: merchant,
    categoryKey: "debt.personal_loan",
  }) as TransactionRow;

/** Shares which row is prompted the way TransactionList does. */
function Harness({ rows }: { rows: TransactionRow[] }) {
  const [promptedId, setPromptedId] = useState<string | null>(null);
  return (
    <>
      {rows.map((r) => (
        <TransactionCategory
          key={r.id}
          row={r}
          categories={categories}
          prompted={promptedId === r.id}
          onChanged={() => setPromptedId(r.id ?? null)}
          onDismiss={() => setPromptedId(null)}
        />
      ))}
    </>
  );
}

function setup(
  rows: TransactionRow[] = [row("t1", "AUTOMATIC PAYMENT - THANK")],
) {
  render(
    <QueryClientProvider
      client={
        new QueryClient({ defaultOptions: { queries: { retry: false } } })
      }
    >
      <Harness rows={rows} />
    </QueryClientProvider>,
  );
  return userEvent.setup();
}

async function pickCardPayment(
  user: ReturnType<typeof userEvent.setup>,
  name = "AUTOMATIC PAYMENT - THANK",
) {
  await user.click(
    screen.getByRole("button", { name: new RegExp(`^Category for ${name}`) }),
  );
  await user.click(screen.getByRole("menuitem", { name: "Transfers" }));
  await user.click(
    screen.getByRole("menuitem", { name: "Credit card payment" }),
  );
}

const patches = () => calls.filter((c) => c.method === "PATCH");

beforeEach(() => {
  calls = [];
  // The CSRF cookie is already there, so apiFetch doesn't fetch /me first.
  document.cookie = "XSRF-TOKEN=test-token";
});

afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

describe("TransactionCategory", () => {
  it("prompts after a change", async () => {
    stubFetch();
    const user = setup();
    await pickCardPayment(user);
    expect(patches()).toEqual([
      {
        method: "PATCH",
        path: "/api/v1/transactions/t1/category",
        body: {
          categoryKey: "transfer.card_payment",
          alwaysForMerchant: false,
        },
      },
    ]);
    expect(
      await screen.findByText("Do this for every “AUTOMATIC PAYMENT - THANK”?"),
    ).toBeInTheDocument();
  });

  it("sends the same category with always", async () => {
    stubFetch();
    const user = setup();
    await pickCardPayment(user);
    await user.click(
      await screen.findByRole("button", { name: "Always do this" }),
    );
    expect(patches()[1]?.body).toEqual({
      categoryKey: "transfer.card_payment",
      alwaysForMerchant: true,
    });
    expect(
      await screen.findByText(
        "Done: every “AUTOMATIC PAYMENT - THANK” is now Credit card payment.",
      ),
    ).toBeInTheDocument();
  });

  it("sends one request on a double click", async () => {
    // Hold the Always request open so the second click lands while it's in flight.
    let release!: (status: number) => void;
    const held = new Promise<number>((resolve) => (release = resolve));
    stubFetch([200, held]);
    const user = setup();
    await pickCardPayment(user);
    const always = await screen.findByRole("button", {
      name: "Always do this",
    });
    await user.dblClick(always);
    expect(always).toBeDisabled();
    const alwaysCalls = () =>
      patches().filter(
        (c) => (c.body as { alwaysForMerchant: boolean }).alwaysForMerchant,
      );
    expect(alwaysCalls()).toHaveLength(1);
    release(200);
    await screen.findByText(/^Done: every/);
    expect(alwaysCalls()).toHaveLength(1);
  });

  it("hides the prompt on dismiss without a request", async () => {
    stubFetch();
    const user = setup();
    await pickCardPayment(user);
    await user.click(await screen.findByRole("button", { name: "Dismiss" }));
    expect(screen.queryByText(/Do this for every/)).not.toBeInTheDocument();
    expect(patches()).toHaveLength(1);
  });

  it("doesn't prompt without a merchant key", async () => {
    stubFetch();
    const user = setup([row("t1", "AUTOMATIC PAYMENT - THANK", "")]);
    await pickCardPayment(user);
    // The picker is disabled while the change saves; once it's enabled again the save is done.
    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: /^Category for AUTOMATIC PAYMENT/ }),
      ).toBeEnabled(),
    );
    expect(patches()).toHaveLength(1);
    expect(screen.queryByText(/Do this for every/)).not.toBeInTheDocument();
  });

  it("doesn't prompt when the change fails", async () => {
    stubFetch([409]);
    const user = setup();
    await pickCardPayment(user);
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(screen.queryByText(/Do this for every/)).not.toBeInTheDocument();
  });

  it("shows the error and keeps the prompt when always fails", async () => {
    stubFetch([200, 409]);
    const user = setup();
    await pickCardPayment(user);
    await user.click(
      await screen.findByRole("button", { name: "Always do this" }),
    );
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(
      screen.getByText("Do this for every “AUTOMATIC PAYMENT - THANK”?"),
    ).toBeInTheDocument();
  });

  it("moves the prompt to the second row changed", async () => {
    stubFetch();
    const user = setup([
      row("t1", "AUTOMATIC PAYMENT - THANK"),
      row("t2", "KFC"),
    ]);
    await pickCardPayment(user);
    await screen.findByText(/Do this for every “AUTOMATIC PAYMENT - THANK”/);
    await pickCardPayment(user, "KFC");
    expect(
      await screen.findByText("Do this for every “KFC”?"),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(/Do this for every “AUTOMATIC PAYMENT - THANK”/),
    ).not.toBeInTheDocument();
  });

  it("never offers one row's pick for another row in the same slot", async () => {
    stubFetch();
    const client = new QueryClient();
    const props = {
      categories,
      prompted: true,
      onChanged: () => {},
      onDismiss: () => {},
    };
    const { rerender } = render(
      <QueryClientProvider client={client}>
        <TransactionCategory
          row={row("t1", "AUTOMATIC PAYMENT - THANK")}
          {...props}
        />
      </QueryClientProvider>,
    );
    const user = userEvent.setup();
    await pickCardPayment(user);
    await screen.findByText(/Do this for every/);
    // The virtualized list reuses this instance for another transaction (keyed by position).
    rerender(
      <QueryClientProvider client={client}>
        <TransactionCategory row={row("t2", "KFC")} {...props} />
      </QueryClientProvider>,
    );
    expect(screen.queryByText(/Do this for every/)).not.toBeInTheDocument();
  });

  it("returns focus to the picker after dismiss", async () => {
    stubFetch();
    const user = setup();
    await pickCardPayment(user);
    await user.click(await screen.findByRole("button", { name: "Dismiss" }));
    expect(
      screen.getByRole("button", { name: /^Category for AUTOMATIC PAYMENT/ }),
    ).toHaveFocus();
  });

  it("returns focus to the picker after always succeeds", async () => {
    stubFetch();
    const user = setup();
    await pickCardPayment(user);
    await user.click(
      await screen.findByRole("button", { name: "Always do this" }),
    );
    await screen.findByText(/^Done: every/);
    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: /^Category for AUTOMATIC PAYMENT/ }),
      ).toHaveFocus(),
    );
  });

  it("offers always again, not done, after a second change", async () => {
    stubFetch();
    const user = setup();
    await pickCardPayment(user);
    await user.click(
      await screen.findByRole("button", { name: "Always do this" }),
    );
    await screen.findByText(/^Done: every/);
    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: /^Category for AUTOMATIC PAYMENT/ }),
      ).toBeEnabled(),
    );
    await user.click(
      screen.getByRole("button", { name: /^Category for AUTOMATIC PAYMENT/ }),
    );
    await user.click(screen.getByRole("menuitem", { name: "Transfers" }));
    await user.click(
      screen.getByRole("menuitem", { name: "Between your accounts" }),
    );
    expect(
      await screen.findByText("Do this for every “AUTOMATIC PAYMENT - THANK”?"),
    ).toBeInTheDocument();
    expect(screen.queryByText(/^Done: every/)).not.toBeInTheDocument();
  });

  it("drops the old offer when a second change fails", async () => {
    stubFetch([200, 409]);
    const user = setup();
    await pickCardPayment(user);
    await screen.findByText(/Do this for every/);
    await user.click(
      screen.getByRole("button", { name: /^Category for AUTOMATIC PAYMENT/ }),
    );
    await user.click(screen.getByRole("menuitem", { name: "Transfers" }));
    await user.click(
      screen.getByRole("menuitem", { name: "Between your accounts" }),
    );
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Always do this" }),
    ).not.toBeInTheDocument();
  });
});
